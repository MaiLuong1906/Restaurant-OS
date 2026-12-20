import datetime
import json
import logging
import re
import unicodedata
import uuid

_ABBREV_MAP = {"j": "gi", "ko": "khong", "k": "khong", "kh": "khong", "dc": "duoc", "mk": "minh", "bn": "bao nhieu"}


def normalize_vn_text(text: str) -> str:
    """Bỏ dấu + mở rộng từ tắt (j->gì, ko/k->không) để khớp câu không dấu."""
    s = unicodedata.normalize("NFD", (text or "").lower().replace("đ", "d"))
    s = "".join(ch for ch in s if not unicodedata.combining(ch))
    return " ".join(_ABBREV_MAP.get(tok, tok) for tok in s.split())


BROWSE_ALL_KEYWORDS = [
    "thuc don", "menu", "tat ca mon", "cac mon", "mon ngon", "mon gi", "gi ngon",
    "co mon gi", "mon gi ngon", "ngon khong", "goi y", "an gi", "tuong tu",
    "mon nao", "recommend", "recommendation", "suggest", "what dishes",
    "popular dishes", "signature dish", "what should i eat", "what should i order",
    "best dishes",
]

from typing import Dict, Any, List, Optional
import httpx
import psycopg
from config import get_settings

logger = logging.getLogger(__name__)

class RealBackendAdapter:
    """Triển khai BackendPort gọi trực tiếp REST API Spring Boot Backend thật."""

    def __init__(self, base_url: Optional[str] = None, client: Optional[httpx.Client] = None):
        settings = get_settings()
        self.base_url = (base_url or settings.backend_api_url).rstrip("/")
        self._client = client or httpx.Client(timeout=10.0)

        # Voucher ở lại dữ liệu SEED theo đúng quyết định §0 (Backend chưa có API voucher)
        # TODO: chuyển sang gọi API thật khi Backend có VoucherController
        self._vouchers = [
            {"code": "PHOCO10", "discount_vnd": 50000, "min_order_vnd": 200000, "expiry": "2026-12-31", "description": "Giảm 50.000 VND cho đơn từ 200.000 VND"},
            {"code": "WELCOME15", "discount_vnd": 70000, "min_order_vnd": 300000, "expiry": "2026-12-31", "description": "Ưu đãi thành viên mới giảm 70.000 VND"}
        ]
        self._redeemed: Dict[str, bool] = {}

    def _convert_to_utc_iso(self, date_str: str, time_str: str) -> str:
        """Quy đổi ngày và giờ Việt Nam (UTC+7) sang Instant ISO UTC string."""
        try:
            # Format time: HH:MM hoặc HH:MM:SS
            t_parts = time_str.strip().split(":")
            hour = int(t_parts[0])
            minute = int(t_parts[1]) if len(t_parts) > 1 else 0
            
            # Format date: YYYY-MM-DD
            d_parts = date_str.strip().split("-")
            year = int(d_parts[0])
            month = int(d_parts[1])
            day = int(d_parts[2])

            vn_tz = datetime.timezone(datetime.timedelta(hours=7))
            dt_vn = datetime.datetime(year, month, day, hour, minute, tzinfo=vn_tz)
            dt_utc = dt_vn.astimezone(datetime.timezone.utc)
            return dt_utc.strftime("%Y-%m-%dT%H:%M:%SZ")
        except Exception:
            # Fallback nếu date/time không chuẩn format
            return f"{date_str}T{time_str}:00Z"

    def search_menu(self, query: str, diet_preference: Optional[str] = None, budget_max: Optional[int] = None) -> Dict[str, Any]:
        url = f"{self.base_url}/dishes"
        try:
            resp = self._client.get(url)
            if resp.status_code != 200:
                logger.error("Failed to fetch dishes from BE: status=%d", resp.status_code)
                return {"is_mock": False, "status": "failed", "dishes": []}

            body = resp.json()
            raw_dishes = body.get("data", [])

            # Lọc theo món đang phục vụ (isAvailable=true)
            available_dishes = [d for d in raw_dishes if d.get("isAvailable", False)]

            q = query.lower()
            q_norm = normalize_vn_text(query)
            results = []
            for d in available_dishes:
                name = d.get("name", "").lower()
                desc = (d.get("description") or "").lower()
                category = (d.get("category") or "").lower()
                price = int(d.get("price", 0))
                name_norm = normalize_vn_text(name)
                desc_norm = normalize_vn_text(desc)

                # Lọc budget nếu có
                if budget_max and price > budget_max:
                    continue

                # Kiểm tra match (cả có dấu lẫn không dấu/viết tắt)
                match = (
                    (q in name) or (name and name in q) or (q in desc) or (q in category)
                    or (name_norm and name_norm in q_norm)
                )
                if diet_preference and diet_preference.lower() == "chay" and "chay" in (name + " " + desc):
                    match = True
                if "chay" in q_norm and ("chay" in name_norm or "chay" in desc_norm):
                    match = True

                # Tìm kiếm từng từ khóa món ăn phổ biến
                for kw in ["pho", "bun", "nem", "lau", "ca phe", "tra", "ruou"]:
                    if re.search(r"\b" + re.escape(kw) + r"\b", q_norm) and kw in name_norm:
                        match = True

                if match:
                    results.append({
                        "dish_id": str(d.get("id")),
                        "name": d.get("name"),
                        "price": price,
                        "description": d.get("description") or "",
                        "imageUrl": d.get("imageUrl"),
                        "category": d.get("category"),
                        "available": True,
                    })

            # Câu hỏi mơ hồ về thực đơn: chỉ gợi ý tối đa 3 món đại diện.
            # Hỏi món cụ thể mà không khớp: trả rỗng để trợ lý nói thật, không trả món đầu danh sách.
            if not results and available_dishes:
                fallback = [d for d in available_dishes if (not budget_max or int(d.get("price", 0)) <= budget_max) and not (diet_preference and diet_preference.lower() != "chay" and diet_preference.lower() in ((d.get("name") or "") + " " + (d.get("description") or "")).lower())]
                is_browse_all = any(kw in q_norm for kw in BROWSE_ALL_KEYWORDS)
                selected = fallback[:3] if (is_browse_all or (diet_preference and diet_preference.lower() != "chay")) else []
                for d in selected:
                    results.append({
                        "dish_id": str(d.get("id")),
                        "name": d.get("name"),
                        "price": int(d.get("price", 0)),
                        "description": d.get("description") or "",
                        "imageUrl": d.get("imageUrl"),
                        "category": d.get("category"),
                        "available": True,
                    })

            return {"is_mock": False, "status": "success", "dishes": results[:3]}
        except Exception as e:
            logger.error(f"Error calling search_menu on BE: {e}")
            return {"is_mock": False, "status": "failed", "dishes": []}

    def get_dish_availability(self, dish_name: Optional[str] = None, dish_id: Optional[str] = None) -> Dict[str, Any]:
        url = f"{self.base_url}/dishes"
        try:
            resp = self._client.get(url)
            if resp.status_code != 200:
                return {"is_mock": False, "status": "failed", "items": []}

            raw_dishes = resp.json().get("data", [])
            items = []
            for d in raw_dishes:
                match = True
                if dish_name and dish_name.lower() not in d.get("name", "").lower():
                    match = False
                if dish_id and str(d.get("id")) != str(dish_id):
                    match = False
                if match:
                    items.append({
                        "dish_id": str(d.get("id")),
                        "name": d.get("name"),
                        "available": bool(d.get("isAvailable")),
                        "price": int(d.get("price", 0)),
                    })
            return {"is_mock": False, "status": "success", "items": items}
        except Exception as e:
            logger.error(f"Error calling get_dish_availability on BE: {e}")
            return {"is_mock": False, "status": "failed", "items": []}

    def check_table_availability(self, date: str, time: str, party_size: int, area_preference: Optional[str] = None) -> Dict[str, Any]:
        iso_time = self._convert_to_utc_iso(date, time)
        url = f"{self.base_url}/reservations/available-tables"
        params = {
            "time": iso_time,
            "guestCount": party_size,
        }
        try:
            resp = self._client.get(url, params=params)
            if resp.status_code != 200:
                logger.error("BE error checking available tables: status=%d", resp.status_code)
                return {"is_mock": False, "status": "failed", "available_tables": []}

            tables_data = resp.json().get("data", [])
            available_tables = []
            for t in tables_data:
                table_id = str(t.get("id"))
                t_num = t.get("tableNumber")
                z_name = t.get("zoneName") or "Sảnh chính"
                available_tables.append({
                    "table_id": table_id,
                    "name": f"{t_num} ({z_name})",
                    "capacity": int(t.get("capacity", 4)),
                    "area": z_name.lower(),
                })

            result: Dict[str, Any] = {
                "is_mock": False,
                "status": "available" if available_tables else "fully_booked",
                "available_tables": available_tables,
                "query": {"date": date, "time": time, "party_size": party_size, "area_preference": area_preference}
            }
            if area_preference and available_tables:
                pref_lower = area_preference.lower()
                matched_area = any(
                    pref_lower in (t.get("area", "").lower() + " " + t.get("name", "").lower())
                    for t in available_tables
                )
                result["area_preference_matched"] = matched_area
                if not matched_area:
                    result["area_note"] = (
                        f"Dữ liệu bàn hiện tại không có thông tin hoặc không đảm bảo vị trí '{area_preference}'. "
                        f"Các bàn trống hiện có đều nằm ở khu vực được ghi trong danh sách."
                    )
            return result
        except Exception as e:
            logger.error(f"Error checking table availability on BE: {e}")
            return {"is_mock": False, "status": "failed", "available_tables": []}

    def create_booking(self, name: str, phone: str, date: str, time: str, party_size: int, table_id: str, note: Optional[str] = None, email: Optional[str] = None, idempotency_key: Optional[str] = None) -> Dict[str, Any]:
        # Nếu chưa có table_id hợp lệ, tra bàn trống và trả danh sách để khách chọn (không tự chọn bàn đầu tiên)
        if not table_id or table_id.startswith("TB-"):
            avail = self.check_table_availability(date, time, party_size)
            tables = avail.get("available_tables", [])
            if not tables:
                return {
                    "is_mock": False,
                    "status": "failed",
                    "message": "Rất tiếc vào khung giờ này nhà hàng không còn bàn trống phù hợp ạ."
                }
            return {
                "is_mock": False,
                "status": "needs_table_selection",
                "available_tables": tables,
                "message": f"Hiện có {len(tables)} bàn trống, bạn muốn chọn bàn nào?"
            }

        iso_time = self._convert_to_utc_iso(date, time)
        idemp = idempotency_key or str(uuid.uuid4())
        url = f"{self.base_url}/reservations"
        payload = {
            "tableId": table_id,
            "customerName": name,
            "customerPhone": phone,
            "guestCount": party_size,
            "reservationTime": iso_time,
            "depositAmount": 0, # Quyết định §0: cọc qua chat = 0 VND
            "notes": note or "",
            "source": "AI_CHAT",
        }
        if email:
            payload["customerEmail"] = email
        headers = {
            "Content-Type": "application/json",
            "X-Idempotency-Key": idemp,
        }

        try:
            resp = self._client.post(url, json=payload, headers=headers)
            if resp.status_code not in (200, 201):
                logger.error("BE error creating reservation: status=%d", resp.status_code)
                if resp.status_code >= 500:
                    return {
                        "is_mock": False,
                        "status": "failed",
                        "message": "Hệ thống đặt bàn hiện đang gặp sự cố, quý khách vui lòng thử lại sau giây lát ạ."
                    }

                # Chỉ lấy message nghiệp vụ ngắn từ JSON 4xx; tuyệt đối không lộ resp.text hay stacktrace
                safe_msg = None
                try:
                    raw_msg = resp.json().get("message")
                    if isinstance(raw_msg, str):
                        cleaned = raw_msg.strip()
                        lowered = cleaned.lower()
                        unsafe_markers = ("exception", "traceback", "<html", "sql", "jdbc", "org.springframework")
                        if cleaned and len(cleaned) <= 200 and not any(m in lowered for m in unsafe_markers):
                            safe_msg = cleaned
                except Exception:
                    safe_msg = None

                return {
                    "is_mock": False,
                    "status": "failed",
                    "message": (
                        f"Đặt bàn không thành công: {safe_msg}"
                        if safe_msg
                        else "Rất tiếc không thể hoàn tất đặt bàn lúc này, quý khách vui lòng chọn bàn hoặc khung giờ khác ạ."
                    ),
                }

            res_data = resp.json().get("data", {})
            res_id = str(res_data.get("id"))
            t_num = res_data.get("tableNumber") or "Bàn ăn"
            z_name = res_data.get("zoneName") or ""

            booking_info = {
                "booking_code": res_id, # Quyết định §0: mã đặt bàn = UUID thật, không sinh mã PC-
                "short_code": res_data.get("shortCode"),
                "email": res_data.get("customerEmail") or email,
                "name": name,
                "phone_masked": f"{phone[:3]}****{phone[-3:]}" if len(phone) >= 7 else phone,
                "date": date,
                "time": time,
                "party_size": party_size,
                "table_id": f"{t_num} ({z_name})" if z_name else t_num,
                "note": note or "",
                "status": "CONFIRMED",
                "idempotency_key": idemp,
            }

            return {
                "is_mock": False,
                "status": "success",
                "message": "Đặt bàn thành công",
                "booking": booking_info
            }
        except Exception as e:
            logger.error(f"Exception calling create_booking on BE: {e}")
            return {
                "is_mock": False,
                "status": "failed",
                "message": "Hệ thống đặt bàn hiện đang bận, quý khách vui lòng thử lại sau giây lát."
            }

    @staticmethod
    def _reservation_details(data: Dict[str, Any]) -> Dict[str, Any]:
        """Chuẩn hóa ReservationResponse của backend thành chi tiết đơn cho AI."""
        date_str = time_str = None
        raw_time = data.get("reservationTime")
        if raw_time:
            try:
                instant = datetime.datetime.fromisoformat(str(raw_time).replace("Z", "+00:00"))
                vn_time = instant.astimezone(datetime.timezone(datetime.timedelta(hours=7)))
                date_str = vn_time.strftime("%Y-%m-%d")
                time_str = vn_time.strftime("%H:%M")
            except Exception:
                pass
        return {
            "booking_code": data.get("id"),
            "short_code": data.get("shortCode"),
            "status": data.get("status"),
            "date": date_str,
            "time": time_str,
            "party_size": data.get("guestCount"),
            "table_number": data.get("tableNumber"),
            "zone_name": data.get("zoneName"),
            "customer_name": data.get("customerName"),
        }

    def lookup_booking(self, booking_code: str, phone: str) -> Dict[str, Any]:
        """Tra cứu trạng thái mới nhất của đơn theo mã + SĐT từ backend thật."""
        clean_code = (booking_code or "").strip()
        try:
            resp = self._client.post(
                f"{self.base_url}/reservations/lookup-by-code",
                json={"bookingCode": clean_code, "phone": (phone or "").strip()},
                headers={"Content-Type": "application/json"},
            )
            if resp.status_code == 200:
                data = (resp.json() or {}).get("data") or {}
                return {"is_mock": False, "status": "success", "booking": self._reservation_details(data)}
            if resp.status_code == 403:
                return {"is_mock": False, "status": "failed",
                        "message": "Số điện thoại không khớp với thông tin đặt bàn. Quý khách vui lòng kiểm tra lại SĐT đã dùng khi đặt bàn ạ."}
            if resp.status_code == 404:
                return {"is_mock": False, "status": "failed",
                        "message": f"Không tìm thấy đơn đặt bàn với mã {clean_code}. Quý khách vui lòng kiểm tra lại mã đặt bàn ạ."}
            logger.warning(f"Lookup reservation {clean_code} returned {resp.status_code}")
            return {"is_mock": False, "status": "failed",
                    "message": "Hiện chưa tra cứu được đơn đặt bàn ạ. Quý khách vui lòng thử lại sau giây lát nhé!"}
        except Exception as e:
            logger.error("Error looking up booking on BE: %s", type(e).__name__)
            return {"is_mock": False, "status": "failed",
                    "message": "Hệ thống tra cứu đặt bàn tạm thời gặp sự cố kết nối, quý khách vui lòng thử lại sau giây lát ạ."}

    def cancel_booking(self, booking_code: str, phone: str, idempotency_key: Optional[str] = None) -> Dict[str, Any]:
        clean_code = booking_code.strip()
        url = f"{self.base_url}/reservations/cancel-by-code"
        payload = {
            "bookingCode": clean_code,
            "phone": (phone or "").strip(),
            "reason": "Khách hủy qua trợ lý AI",
        }
        headers = {"Content-Type": "application/json"}
        if idempotency_key:
            headers["X-Idempotency-Key"] = idempotency_key

        try:
            resp = self._client.post(url, json=payload, headers=headers)
            if resp.status_code == 200:
                data = {}
                try:
                    data = (resp.json() or {}).get("data") or {}
                except Exception:
                    data = {}
                return {
                    "is_mock": False,
                    "status": "success",
                    "message": f"Hủy đặt bàn {clean_code} thành công",
                    "booking_code": clean_code,
                    "booking": self._reservation_details(data) if data else None,
                }
            elif resp.status_code == 403:
                logger.warning(f"Cancel reservation {clean_code} rejected: phone mismatch (403)")
                return {
                    "is_mock": False,
                    "status": "failed",
                    "message": "Số điện thoại không khớp với thông tin đặt bàn. Quý khách vui lòng kiểm tra lại SĐT đã dùng khi đặt bàn ạ."
                }
            elif resp.status_code == 404:
                logger.warning(f"Cancel reservation {clean_code} not found (404)")
                return {
                    "is_mock": False,
                    "status": "failed",
                    "message": f"Không tìm thấy đơn đặt bàn với mã {clean_code}. Quý khách vui lòng kiểm tra lại mã đặt bàn ạ."
                }
            else:
                logger.warning(f"Cancel reservation {clean_code} returned {resp.status_code}")
                return {
                    "is_mock": False,
                    "status": "failed",
                    "message": f"Không thể hủy đặt bàn {clean_code}. Quý khách vui lòng kiểm tra lại mã đặt bàn và số điện thoại ạ."
                }
        except Exception as e:
            logger.error("Error cancelling booking on BE: %s", type(e).__name__)
            return {
                "is_mock": False,
                "status": "failed",
                "message": "Hệ thống hủy đặt bàn tạm thời gặp sự cố kết nối, quý khách vui lòng thử lại sau giây lát ạ."
            }

    def get_voucher(self, phone: Optional[str] = None, booking_code: Optional[str] = None) -> Dict[str, Any]:
        # Giữ nguyên logic SEED theo đúng quyết định §0 (Backend chưa có API voucher)
        return {
            "is_mock": True,
            "status": "success",
            "vouchers": self._vouchers,
            "phone_provided": bool(phone),
            "booking_code": booking_code
        }

    def redeem_voucher(self, voucher_code: str, booking_code: str, phone: Optional[str] = None, idempotency_key: Optional[str] = None) -> Dict[str, Any]:
        # Giữ nguyên logic SEED theo đúng quyết định §0 (Backend chưa có API voucher)
        v_upper = voucher_code.strip().upper()
        found = next((v for v in self._vouchers if v["code"] == v_upper), None)
        if not found:
            return {"is_mock": True, "status": "failed", "message": f"Mã voucher {voucher_code} không hợp lệ hoặc đã hết hạn"}
        
        redeem_key = f"{v_upper}_{booking_code}"
        if redeem_key in self._redeemed:
            return {"is_mock": True, "status": "failed", "message": f"Mã voucher {voucher_code} đã được sử dụng cho đặt bàn này"}
        
        self._redeemed[redeem_key] = True
        return {
            "is_mock": True,
            "status": "success",
            "message": f"Áp dụng thành công voucher {v_upper}",
            "discount_vnd": found["discount_vnd"],
            "booking_code": booking_code
        }

    def find_active_booking_by_phone_and_slot(self, phone: str, date: str, time: str) -> Optional[Dict[str, Any]]:
        """Tra cứu đơn đặt bàn đang hoạt động (PENDING/CONFIRMED) trong khung ±2 giờ cho cùng SĐT trên Postgres."""
        if not phone or not date or not time:
            return None
        settings = get_settings()
        db_url = settings.database_url or "postgresql://postgres:postgres@localhost:5434/restaurant_os"
        iso_time = self._convert_to_utc_iso(date, time)
        try:
            with psycopg.connect(db_url, connect_timeout=1) as conn:
                with conn.cursor() as cur:
                    cur.execute(
                        """
                        SELECT r.id, r.guest_count, r.reservation_time AT TIME ZONE 'Asia/Ho_Chi_Minh', r.status,
                               COALESCE(t.table_number, '') AS table_number
                        FROM table_reservations r
                        LEFT JOIN restaurant_tables t ON t.id = r.table_id
                        WHERE r.customer_phone = %s
                          AND r.status IN ('PENDING', 'CONFIRMED')
                          AND r.reservation_time BETWEEN (%s::timestamptz - INTERVAL '2 hours') AND (%s::timestamptz + INTERVAL '2 hours')
                        ORDER BY r.created_at DESC
                        LIMIT 1;
                        """,
                        (phone, iso_time, iso_time),
                    )
                    row = cur.fetchone()
                    if not row:
                        return None
                    res_id, guest_count, local_dt, status, table_number = row
                    return {
                        "booking_code": str(res_id),
                        "party_size": int(guest_count),
                        "date": local_dt.strftime("%Y-%m-%d") if local_dt else date,
                        "time": local_dt.strftime("%H:%M") if local_dt else time,
                        "status": str(status),
                        "table_id": table_number or "Bàn đã đặt",
                        "phone": phone,
                    }
        except Exception as e:
            logger.debug(f"find_active_booking_by_phone_and_slot skipped: {e}")
            return None
