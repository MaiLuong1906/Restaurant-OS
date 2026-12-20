from typing import Protocol, Dict, Any, List, Optional
import json
import os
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


class BackendPort(Protocol):
    def check_table_availability(self, date: str, time: str, party_size: int, area_preference: Optional[str] = None) -> Dict[str, Any]:
        ...
    def create_booking(self, name: str, phone: str, date: str, time: str, party_size: int, table_id: str, note: Optional[str] = None, email: Optional[str] = None, idempotency_key: Optional[str] = None) -> Dict[str, Any]:
        ...
    def get_voucher(self, phone: Optional[str] = None, booking_code: Optional[str] = None) -> Dict[str, Any]:
        ...
    def redeem_voucher(self, voucher_code: str, booking_code: str, phone: Optional[str] = None, idempotency_key: Optional[str] = None) -> Dict[str, Any]:
        ...
    def cancel_booking(self, booking_code: str, phone: str, idempotency_key: Optional[str] = None) -> Dict[str, Any]:
        ...

    def lookup_booking(self, booking_code: str, phone: str) -> Dict[str, Any]:
        ...
    def search_menu(self, query: str, diet_preference: Optional[str] = None, budget_max: Optional[int] = None) -> Dict[str, Any]:
        ...
    def get_dish_availability(self, dish_name: Optional[str] = None, dish_id: Optional[str] = None) -> Dict[str, Any]:
        ...
    def find_active_booking_by_phone_and_slot(self, phone: str, date: str, time: str) -> Optional[Dict[str, Any]]:
        ...

class MockBackendAdapter:
    """Mock implementation of BackendPort with idempotency and realistic sample responses."""
    def __init__(self, data_dir: Optional[str] = None):
        self._data_dir = data_dir or os.path.join(os.path.dirname(os.path.dirname(__file__)), "data")
        self._bookings: Dict[str, Dict[str, Any]] = {}
        self._session_bookings: Dict[str, str] = {}
        self._vouchers = [
            {"code": "PHOCO10", "discount_vnd": 50000, "min_order_vnd": 200000, "expiry": "2026-12-31", "description": "Giảm 50.000 VND cho đơn từ 200.000 VND"},
            {"code": "WELCOME15", "discount_vnd": 70000, "min_order_vnd": 300000, "expiry": "2026-12-31", "description": "Ưu đãi thành viên mới giảm 70.000 VND"}
        ]
        self._redeemed: Dict[str, bool] = {}

    def _get_dishes_data(self) -> List[Dict[str, Any]]:
        file_path = os.path.join(self._data_dir, "dish_availability.json")
        if os.path.exists(file_path):
            with open(file_path, "r", encoding="utf-8") as f:
                return json.load(f)
        return []

    def check_table_availability(self, date: str, time: str, party_size: int, area_preference: Optional[str] = None) -> Dict[str, Any]:
        area = area_preference.lower() if area_preference else "trong nhà"
        return {
            "is_mock": True,
            "status": "available",
            "available_tables": [
                {"table_id": "TB-01", "name": "Bàn 1 (Sân vườn)", "capacity": 4, "area": "sân vườn"},
                {"table_id": "TB-02", "name": "Bàn 2 (Gần cửa sổ)", "capacity": 6, "area": "cửa sổ"},
                {"table_id": "TB-03", "name": "Bàn 3 (Yên tĩnh)", "capacity": party_size if party_size > 4 else 4, "area": area}
            ],
            "query": {"date": date, "time": time, "party_size": party_size, "area_preference": area}
        }

    def create_booking(self, name: str, phone: str, date: str, time: str, party_size: int, table_id: str, note: Optional[str] = None, email: Optional[str] = None, idempotency_key: Optional[str] = None) -> Dict[str, Any]:
        if not table_id:
            avail = self.check_table_availability(date, time, party_size)
            tables = avail.get("available_tables", [])
            if not tables:
                return {
                    "is_mock": True,
                    "status": "failed",
                    "message": "Rất tiếc vào khung giờ này nhà hàng không còn bàn trống phù hợp ạ."
                }
            return {
                "is_mock": True,
                "status": "needs_table_selection",
                "available_tables": tables,
                "message": f"Hiện có {len(tables)} bàn trống, bạn muốn chọn bàn nào?"
            }

        # Deduplication check by (phone, date, time)
        dedup_key = f"{phone}_{date}_{time}"
        if dedup_key in self._bookings and self._bookings[dedup_key].get("status") != "CANCELLED":
            return {
                "is_mock": True,
                "status": "success",
                "message": "Đơn đặt bàn đã tồn tại trước đó",
                "booking": self._bookings[dedup_key]
            }

        booking_code = f"PC-{uuid.uuid4().hex[:6].upper()}"
        booking_data = {
            "booking_code": booking_code,
            "short_code": booking_code,
            "email": email,
            "name": name,
            "phone": phone,
            "phone_masked": f"{phone[:3]}****{phone[-3:]}" if len(phone) >= 7 else phone,
            "date": date,
            "time": time,
            "party_size": party_size,
            "table_id": table_id,
            "note": note or "",
            "status": "CONFIRMED",
            "idempotency_key": idempotency_key or str(uuid.uuid4())
        }
        self._bookings[dedup_key] = booking_data
        self._bookings[booking_code] = booking_data
        return {
            "is_mock": True,
            "status": "success",
            "message": "Đặt bàn thành công",
            "booking": booking_data
        }

    def get_voucher(self, phone: Optional[str] = None, booking_code: Optional[str] = None) -> Dict[str, Any]:
        return {
            "is_mock": True,
            "status": "success",
            "vouchers": self._vouchers,
            "phone_provided": bool(phone),
            "booking_code": booking_code
        }

    def redeem_voucher(self, voucher_code: str, booking_code: str, phone: Optional[str] = None, idempotency_key: Optional[str] = None) -> Dict[str, Any]:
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

    def lookup_booking(self, booking_code: str, phone: str) -> Dict[str, Any]:
        code_upper = booking_code.strip().upper()
        b = self._bookings.get(code_upper)
        if not b:
            return {"is_mock": True, "status": "failed", "message": f"Không tìm thấy đơn đặt bàn với mã {code_upper}."}
        return {"is_mock": True, "status": "success", "booking": dict(b)}

    def cancel_booking(self, booking_code: str, phone: str, idempotency_key: Optional[str] = None) -> Dict[str, Any]:
        code_upper = booking_code.strip().upper()
        if code_upper in self._bookings:
            b = self._bookings[code_upper]
            b["status"] = "CANCELLED"
            return {"is_mock": True, "status": "success", "message": f"Hủy đặt bàn {code_upper} thành công", "booking_code": code_upper}
        return {"is_mock": True, "status": "success", "message": f"Đã ghi nhận yêu cầu hủy đặt bàn {code_upper}", "booking_code": code_upper}

    def search_menu(self, query: str, diet_preference: Optional[str] = None, budget_max: Optional[int] = None) -> Dict[str, Any]:
        dishes = self._get_dishes_data()
        q = query.lower()
        q_norm = normalize_vn_text(query)
        results = []
        for d in dishes:
            name_norm = normalize_vn_text(d["name"])
            match = (
                (q in d["name"].lower()) or (d["name"].lower() in q)
                or (name_norm and name_norm in q_norm)
                or (diet_preference and diet_preference.lower() in d["name"].lower())
            )
            if "chay" in q_norm and "chay" in name_norm:
                match = True
            if match:
                results.append(d)
        if not results:
            is_browse_all = any(kw in q_norm for kw in BROWSE_ALL_KEYWORDS)
            results = dishes[:3] if is_browse_all else []
        return {"is_mock": False, "status": "success", "dishes": results[:3]}

    def get_dish_availability(self, dish_name: Optional[str] = None, dish_id: Optional[str] = None) -> Dict[str, Any]:
        dishes = self._get_dishes_data()
        if dish_name:
            q = dish_name.lower()
            matched = [d for d in dishes if q in d["name"].lower()]
            return {"is_mock": False, "status": "success", "items": matched}
        if dish_id:
            matched = [d for d in dishes if d["dish_id"] == dish_id]
            return {"is_mock": False, "status": "success", "items": matched}
        return {"is_mock": False, "status": "success", "items": dishes}

    def find_active_booking_by_phone_and_slot(self, phone: str, date: str, time: str) -> Optional[Dict[str, Any]]:
        if not phone or not date or not time:
            return None
        try:
            th, tm = map(int, time.split(":"))
            target_mins = th * 60 + tm
        except Exception:
            return None
        seen_codes = set()
        for b in self._bookings.values():
            code = b.get("booking_code")
            if not code or code in seen_codes:
                continue
            seen_codes.add(code)
            if b.get("status") == "CANCELLED":
                continue
            if str(b.get("phone") or "") == str(phone) and str(b.get("date") or "") == str(date):
                try:
                    bh, bm = map(int, str(b.get("time", "")).split(":"))
                    if abs((bh * 60 + bm) - target_mins) <= 120:
                        return b
                except Exception:
                    continue
        return None
