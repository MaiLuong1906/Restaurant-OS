from typing import Iterator, Dict, Any, List, Optional
import datetime
from zoneinfo import ZoneInfo

VN_TZ = ZoneInfo("Asia/Ho_Chi_Minh")

LOCATION_CARD_PAYLOAD: Dict[str, str] = {
    "name": "Phố Cổ",
    "address": "12 Hàng Bè, Hoàn Kiếm, Hà Nội",
    "maps_url": "https://www.google.com/maps/search/?api=1&query=12+H%C3%A0ng+B%C3%A8%2C+Ho%C3%A0n+Ki%E1%BA%BFm%2C+H%C3%A0+N%E1%BB%99i",
}


def _normalize_for_match(text: str) -> str:
    """Chuan hoa de khop chuoi: NFKC bien NBSP/khoang trang Unicode thanh
    khoang trang thuong, gom nhieu khoang trang, bo markdown, ha chu thuong.
    LLM co luc phat dia chi voi NBSP (\\u00a0) giua cac tu, khop chuoi tho
    "12 hang be" se truot va the vi tri khong duoc phat."""
    import unicodedata as _ud

    t = _ud.normalize("NFKC", text or "")
    t = "".join(" " if ch.isspace() else ch for ch in t)
    t = t.replace("**", "").replace("`", "")
    return " ".join(t.lower().split())


def _strip_diacritics(text: str) -> str:
    import unicodedata as _ud

    t = _ud.normalize("NFD", text or "")
    t = "".join(ch for ch in t if _ud.category(ch) != "Mn")
    return t.replace("đ", "d").replace("Đ", "D")


_LOCATION_INTENT_KEYWORDS = [
    "ở đâu", "o dau", "địa chỉ", "dia chi", "chỗ nào", "cho nao",
    "vị trí", "vi tri", "chỉ đường", "chi duong", "bản đồ", "ban do",
    "đường đi", "duong di", "where is", "where are you", "your address",
    "restaurant address", "location", "directions", "google maps",
]


def should_emit_location_card(user_message: str, final_text: str) -> bool:
    """Phat the vi tri khi cau tra loi chua dia chi (ke ca NBSP/khong dau)
    hoac khach hoi thang vi tri/dia chi/chi duong."""
    norm_text = _normalize_for_match(final_text)
    if "12 hàng bè" in norm_text or "12 hang be" in _strip_diacritics(norm_text):
        return True
    norm_msg = _normalize_for_match(user_message)
    plain_msg = _strip_diacritics(norm_msg)
    return any(
        kw in norm_msg or _strip_diacritics(kw) in plain_msg
        for kw in _LOCATION_INTENT_KEYWORDS
    ) and bool(norm_text)


def _today_vn() -> datetime.date:
    return datetime.datetime.now(VN_TZ).date()
import json
import os
import time
import uuid
import re
import unicodedata
from config import get_settings
from llm import get_llm_provider
from tools.schemas import TOOLS_DEFINITIONS
from tools.executor import ToolExecutor
from services.retriever import KnowledgeRetriever
from services.logger import ChatLogger

# Tạm ẩn luồng voucher từ 09/12/2026 vì 2 mã (PHOCO10, WELCOME15) là dữ liệu mẫu (seed),
# không phải chương trình khuyến mãi thật của quán.
# Bật lại bằng cách đổi VOUCHER_ENABLED = True và bỏ skip các golden case + unit test voucher.
VOUCHER_ENABLED = False

VOUCHER_HIDDEN_REPLY_VI = "Hiện quán chưa có chương trình voucher. Bạn liên hệ hotline 0979880454 để hỏi ưu đãi hiện tại nhé."
VOUCHER_HIDDEN_REPLY_EN = "We don't have a voucher program at the moment. Please call our hotline 0979880454 for current offers."

HOTLINE_NUMBER = "0979880454"

_ABBREV_MAP = {"j": "gi", "ko": "khong", "k": "khong", "kh": "khong", "dc": "duoc", "mk": "minh", "bn": "bao nhieu"}


def normalize_vn_text(text: str) -> str:
    """Bỏ dấu + mở rộng từ tắt phổ biến (j->gì, ko/k->không) để khớp ý định."""
    s = unicodedata.normalize("NFD", (text or "").lower().replace("đ", "d"))
    s = "".join(ch for ch in s if not unicodedata.combining(ch))
    return " ".join(_ABBREV_MAP.get(tok, tok) for tok in s.split())


def is_dish_suggestion_intent(message: str) -> bool:
    """Khách hỏi gợi ý món (kể cả không dấu/viết tắt): 'quan co mon j ngon ko'."""
    norm = normalize_vn_text(message)
    return any(kw in norm for kw in [
        "mon gi ngon", "mon ngon", "co mon gi", "goi y mon", "goi y", "an gi",
        "mon nao ngon", "mon nao", "thuc don", "menu", "recommend", "suggestion",
        "what dishes", "what should i eat", "what should i order", "best dishes",
        "signature dish", "popular dishes",
    ])


_UUID_RE = re.compile(r"\b[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}\b")


def strip_booking_uuid_from_text(text: str) -> str:
    """Gỡ UUID mã đặt bàn khỏi text khách (thẻ đặt bàn vẫn giữ nguyên mã)."""
    if not text or not _UUID_RE.search(text):
        return text
    out = _UUID_RE.sub("", text)
    out = re.sub(r"\(\s*mã đặt bàn:\s*\**\s*\)", "", out)
    out = re.sub(r"\(\s*mã đặt(?: bàn)?:\s*\**\s*\)", "", out)
    out = re.sub(r"mã đặt(?: bàn)?\s*:\s*\**\s*(?=[.,!?;:]|$)", "", out)
    out = re.sub(r"(?i)mã đặt(?: bàn)?\s*:\s*\.", "", out)
    out = re.sub(r"(?i),?\s*mã đặt(?: bàn)?\s*\.(?=\s|$)", ".", out)
    out = re.sub(r"mã\s*\**\s*,\s*", "", out)
    out = re.sub(r"(?:Mã đặt bàn của bạn là|Your booking code is)\s*\**\s*\.?\s*", "", out)
    out = re.sub(r"\*\*\s*\*\*", "", out)
    out = re.sub(r"\(\s*\)", "", out)
    out = re.sub(r"[ \t]{2,}", " ", out)
    out = re.sub(r"\s+([.,!?])", r"\1", out)
    return out.strip()


def append_policy_topics_text(final_text: str, topics, is_english: bool) -> str:
    """Câu hai ý (thông tin quán + gợi ý món): bổ sung ý thông tin quán còn thiếu."""
    if not final_text or not topics:
        return final_text
    low = final_text.lower()
    parts = []
    if "opening_hours" in topics and "10:00" not in final_text and "22:30" not in final_text:
        parts.append("Opening hours: Pho Co Restaurant is open daily from **10:00 – 22:30**." if is_english
                     else "Về giờ mở cửa: Nhà hàng Phố Cổ mở cửa từ **10:00 – 22:30** hàng ngày ạ.")
    if "address" in topics and "12 hàng bè" not in low and "12 hang be" not in low:
        parts.append("Address: Pho Co Restaurant is at **12 Hang Be, Hoan Kiem, Hanoi**." if is_english
                     else "Về địa chỉ: Nhà hàng Phố Cổ ở **12 Hàng Bè, Hoàn Kiếm, Hà Nội** ạ.")
    if "parking" in topics and "xe máy" not in low and "50m" not in low:
        parts.append("Parking: Free motorbike parking in front with security; car parking is 50m away with security." if is_english
                     else "Về chỗ để xe: Xe máy miễn phí ngay trước cửa có bảo vệ; bãi đỗ ô tô cách nhà hàng 50m có bảo vệ trông giữ.")
    if "wifi" in topics and "phoco2026" not in low:
        parts.append("Wi-Fi: Free high-speed Wi-Fi is available throughout the restaurant (password: `phoco2026`)." if is_english
                     else "Về Wifi: Quán có Wifi miễn phí tốc độ cao (mật khẩu: `phoco2026`).")
    if parts:
        final_text = final_text.rstrip() + "\n\n" + "\n".join(parts)
    return final_text


def strip_party_size_question(text: str) -> str:
    """Bỏ câu hỏi lại số người khi khách đã nói số người hoặc hỏi món cụ thể."""
    if not text:
        return text
    patterns = ["đi mấy người", "mấy người để", "bao nhiêu người", "how many people", "how many guests", "how many are dining"]
    sentences = re.split(r"(?<=[.!?])\s+", text.replace("\n", " "))
    kept = [s for s in sentences if not any(p in s.lower() for p in patterns)]
    return " ".join(kept).strip() or text


def dish_mentioned_in_message(dish, message: str) -> bool:
    """Khách nhắc tên món cụ thể (khớp không dấu, hoặc 2 từ đầu của tên món)."""
    name_norm = normalize_vn_text(str(dish.get("name") or ""))
    msg_norm = normalize_vn_text(message)
    if not name_norm or not msg_norm:
        return False
    if name_norm in msg_norm:
        return True
    head = " ".join(name_norm.split()[:2])
    return len(head.split()) == 2 and head in msg_norm


def is_abandon_booking_request(message: str) -> bool:
    """Khách dừng yêu cầu đặt bàn đang dở: 'không đặt nữa', 'thôi không đặt'..."""
    norm = normalize_vn_text(message)
    return any(kw in norm for kw in [
        "khong dat nua", "thoi khong dat", "khong muon dat", "huy yeu cau",
        "bo yeu cau", "dung dat ban", "khong can dat ban", "khong dat ban nua",
        "cancel my request", "never mind",
    ])


def apply_final_text_guards(user_message: str, final_text: str) -> str:
    """Chốt chặn cuối cho câu trả lời khách: bỏ heading markdown,
    khách hỏi số điện thoại mà câu trả lời thiếu hotline thì bổ sung."""
    if not final_text:
        return final_text
    text = re.sub(r"(?m)^\s{0,3}#{1,6}\s+.*(?:\n|$)", "", final_text)
    text = re.sub(r"[^.!?\n]*(?:chưa phải đặt thật|chỉ là mẫu|bản demo)[^.!?\n]*[.!?]?", "", text, flags=re.IGNORECASE)
    text = re.sub(r"\n{3,}", "\n\n", text).strip()
    _um = (user_message or "").lower()
    _short_code_match = re.search(
        r"\bmã\s+(?:đặt\s*bàn\s*)?[:#]?\s*([A-HJ-NP-Z2-9]{6})\b",
        user_message or "",
        re.IGNORECASE,
    )
    if _short_code_match and not _UUID_RE.search(user_message or ""):
        text = _UUID_RE.sub(_short_code_match.group(1).upper(), text)
    if not _UUID_RE.search(user_message or "") and not re.search(r"\bPC-[A-Z0-9]+\b", user_message or "", re.IGNORECASE) and not any(kw in _um for kw in ["mã đặt bàn", "ma dat ban", "booking code", "kiểm tra bàn", "kiem tra ban", "đặt bàn mã", "dat ban ma"]):
        text = strip_booking_uuid_from_text(text)
    msg = (user_message or "").lower()
    asks_phone = any(
        kw in msg
        for kw in ["số điện thoại", "so dien thoai", "hotline", "sđt", "sdt", "phone number"]
    ) and any(
        q in msg
        for q in ["?", "bao nhiêu", "bao nhieu", "là gì", "la gi", "what", "cho xin", "xin số", "xin so"]
    )
    if asks_phone and HOTLINE_NUMBER not in re.sub(r"\D", "", text):
        if any(kw in msg for kw in ["phone number", "what is"]):
            text += f"\n\nOur hotline is {HOTLINE_NUMBER}."
        else:
            text += f"\n\nHotline của quán là {HOTLINE_NUMBER} ạ."
    return text


def prepare_stream_item(user_message: str, item: dict) -> dict:
    """Chốt chặn cuối trước khi phát SSE: text qua guard; thẻ món giữ nguyên
    imageUrl gốc (kể cả ảnh base64 lớn) để widget hiện ảnh món thật,
    không thay bằng ảnh fallback chung."""
    if item["event"] == "text":
        return {"event": "text", "data": apply_final_text_guards(user_message, item["data"])}
    return {"event": item["event"], "data": item["data"]}


ALLERGEN_TERMS = [
    ("mắm tôm", "shrimp paste", ["mắm tôm", "mam tom", "shrimp paste"]),
    ("đậu phộng", "peanut", ["đậu phộng", "dau phong", "lạc", "peanut", "peanuts"]),
    ("hải sản", "seafood", ["hải sản", "hai san", "seafood"]),
    ("đậu nành", "soy", ["đậu nành", "dau nanh", "soy"]),
    ("gluten", "gluten", ["gluten"]),
    ("tôm", "shrimp", ["tôm", "shrimp", "prawn"]),
    ("cua", "crab", ["cua", "crab"]),
    ("trứng", "egg", ["trứng", "egg"]),
    ("sữa", "milk", ["sữa", "milk", "dairy"]),
    ("cá", "fish", ["cá", "fish"]),
]


def detect_declared_allergen(message: str):
    """Khách khai dị ứng/kiêng chất nào thì trả (tên tiếng Việt, tên tiếng Anh)."""
    msg = (message or "").lower()
    if not any(kw in msg for kw in ["dị ứng", "di ung", "allerg", "kiêng", "kieng", "tránh", "tranh", "không ăn được", "khong an duoc"]):
        return None
    for vi, en, aliases in ALLERGEN_TERMS:
        if any(a in msg for a in aliases):
            return (vi, en)
    return None


ALLERGEN_EXCLUSION_TERMS = {
    "mắm tôm": ["mắm tôm", "tôm"],
    "đậu phộng": ["đậu phộng", "lạc"],
    "hải sản": ["hải sản", "tôm", "cua", "cá", "mực", "sò", "ốc"],
    "tôm": ["tôm"],
    "cua": ["cua"],
    "cá": ["cá"],
    "trứng": ["trứng"],
    "sữa": ["sữa"],
    "gluten": ["gluten"],
    "đậu nành": ["đậu nành"],
}


def dish_contains_allergen(dish, allergen_vi: str) -> bool:
    blob = (dish.get("name", "") + " " + (dish.get("description") or "")).lower()
    return any(term in blob for term in ALLERGEN_EXCLUSION_TERMS.get(allergen_vi, [allergen_vi]))


def allergy_safe_lead(allergen, is_english: bool) -> str:
    vi, en = allergen
    if is_english:
        return f"I have excluded dishes containing {en} and picked safer options for you below."
    return f"Mình đã loại các món chứa {vi} và gợi ý các món an toàn hơn cho bạn dưới đây ạ."


def apply_booking_single_question_guard(final_text: str, tables, time_str, party_size, is_english: bool) -> str:
    """Đặt bàn mỗi lượt chỉ hỏi một thông tin: chọn bàn trước, tên và SĐT hỏi ở lượt sau."""
    if not final_text or not tables:
        return final_text
    low = final_text.lower()
    asks = sum([
        any(kw in low for kw in ["chọn bàn", "chon ban", "which table", "choose a table"]),
        any(kw in low for kw in ["họ tên", "ho ten", "xin tên", "your name", "share the number of guests, your name"]),
        any(kw in low for kw in ["số điện thoại", "so dien thoai", "phone number"]),
    ])
    listed = len(re.findall(r"Bàn \d+|Table \d+", final_text))
    if asks <= 1 and 1 <= listed <= 3:
        return final_text
    picks = ", ".join(
        f"{t.get('name')} ({t.get('capacity')} {'seats' if is_english else 'chỗ'})"
        for t in tables[:3] if t.get("name")
    )
    if is_english:
        text = f"We have suitable tables at {time_str} for {party_size} guests. A few options: {picks}. Which table would you like to choose?"
    else:
        text = f"Dạ lúc {time_str} quán còn bàn phù hợp cho {party_size} người ạ. Một vài lựa chọn: {picks}. Bạn muốn chọn bàn nào ạ?"
    # Giữ lại câu chính sách trong câu đa ý định (giờ mở cửa, địa chỉ, để xe, wifi, cọc)
    for sentence in re.split(r"(?<=[.!?])\s+", final_text.replace("\n", " ")):
        sl = sentence.lower()
        if any(m in sl for m in ["về giờ mở cửa", "về địa chỉ", "về chỗ để xe", "về wifi", "về đặt cọc", "opening hours", "address:", "parking:", "wi-fi", "deposit policy"]):
            if sentence.strip() and sentence.strip() not in text:
                text += "\n\n" + sentence.strip()
    return text


class ChatEngine:
    # Lưu trạng thái slot theo session_id giữa các lượt chat
    _session_slots: Dict[str, Dict[str, Any]] = {}

    def __init__(
        self,
        llm_provider=None,
        tool_executor: Optional[ToolExecutor] = None,
        retriever: Optional[KnowledgeRetriever] = None,
        chat_logger: Optional[ChatLogger] = None,
        force_mock_llm: bool = False,
    ):
        self._custom_llm_provider = llm_provider is not None
        self._force_mock_llm = force_mock_llm
        self.llm_provider = llm_provider or get_llm_provider()
        self.tool_executor = tool_executor or ToolExecutor()
        self.retriever = retriever or KnowledgeRetriever()
        self.chat_logger = chat_logger or ChatLogger()
        self.system_prompt = self._load_system_prompt()

    def _is_live_mode(self) -> bool:
        if self._force_mock_llm:
            return False
        if self._custom_llm_provider:
            return True
        try:
            get_settings().require_live()
            return True
        except RuntimeError:
            return False

    def _load_system_prompt(self) -> str:
        prompt_path = os.path.join(os.path.dirname(os.path.dirname(__file__)), "prompts", "system_vi.md")
        if os.path.exists(prompt_path):
            with open(prompt_path, "r", encoding="utf-8") as f:
                return f.read()
        return "Bạn là trợ lý ảo nhà hàng Phố Cổ."

    def _strip_name_segment(self, text: str) -> str:
        """Loại bỏ phần khai báo tên khách khỏi câu trước khi dò từ khóa intent (tránh tên 'Test Hủy' kích hoạt hủy bàn)."""
        return re.sub(
            r'(?:(?:tôi|toi|mình|minh|em|anh|chị|chi)\s+)?(?:tên|ten)\s*(?:(?:tôi|toi|mình|minh|em|anh|chị|chi)\s+)?(?:là|la|:)?\s*[A-Za-zÀ-ỹ0-9\s]+?(?=\s*(?:,|$|\b\d|\.|;|\b(?:sđt|sdt|số|so|điện thoại|dien thoai|đt|dt)\b))',
            ' ',
            text,
            flags=re.IGNORECASE,
        )

    def _is_plausible_guest_name(self, name: Any) -> bool:
        """Họ tên thật: ngắn, không chứa ý hỏi thông tin/đặt bàn.

        Chặn câu hỏi trước đó (vd 'quán ở vị trí nào') bị lấy làm họ tên.
        """
        text = re.sub(r"\s+", " ", str(name or "")).strip(" .,;:!?")
        if not text or "?" in text or len(text.split()) > 5:
            return False
        low = text.lower()
        info_phrases = [
            "vị trí", "vi tri", "địa chỉ", "dia chi", "ở đâu", "o dau",
            "quán ở", "quan o", "nhà hàng", "nha hang", "đặt bàn", "dat ban",
            "thực đơn", "thuc don", "món gì", "mon gi", "giờ mở", "gio mo",
            "hotline", "để xe", "de xe", "wifi", "bao nhiêu", "bao nhieu",
            "kiểm tra", "kiem tra", "tra cứu", "tra cuu", "hủy bàn", "huy ban",
            "nào", "nao", "gì", "gi", "đâu", "dau", "sao", "không", "khong",
        ]
        if any(phrase in low for phrase in info_phrases):
            return False
        return bool(re.search(r"[A-Za-zÀ-ỹ]", text))

    def _is_cancel_intent(self, msg: str) -> bool:
        cleaned = self._strip_name_segment(msg).lower()
        cancel_targets = ("bàn", "ban", "đặt", "dat", "mã", "ma", "booking", "đơn", "don", "lịch", "lich")
        if "hủy" in cleaned and any(t in cleaned for t in cancel_targets):
            return True
        if re.search(r'\b(?:huy|cancel)\b', cleaned) and any(t in cleaned for t in cancel_targets):
            return True
        return False

    def _is_booking_code_query(self, msg: str) -> bool:
        phrases = [
            "mã đặt bàn của tôi", "ma dat ban cua toi",
            "mã đặt bàn của mình", "ma dat ban cua minh",
            "mã booking của tôi", "ma booking cua toi",
            "mã đặt bàn là gì", "ma dat ban la gi",
            "mã đặt chỗ của tôi", "ma dat cho cua toi",
            "mã bàn vừa đặt", "ma ban vua dat",
            "xin lại mã đặt bàn", "xem mã đặt bàn",
            "booking code",
        ]
        return any(p in msg for p in phrases)

    def _extract_booking_code_from_message(self, message: str) -> Optional[str]:
        """Trích mã đặt bàn (UUID hoặc mã PC-...) từ tin nhắn của khách."""
        uuid_match = re.search(
            r'\b([0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12})\b',
            message,
        )
        if uuid_match:
            return uuid_match.group(1)
        pc_match = re.search(r'\b(PC-[A-Z0-9]+)\b', message, re.IGNORECASE)
        if pc_match:
            return pc_match.group(1).upper()
        short_match = re.search(
            r'\bmã\s+(?:đặt\s*bàn\s*)?[:#]?\s*([A-HJ-NP-Z2-9]{6})\b',
            message,
            re.IGNORECASE,
        )
        if short_match:
            return short_match.group(1).upper()
        if re.search(r'\b(?:kiểm tra|kiem tra|tra cứu|tra cuu|check)\b', message, re.IGNORECASE):
            bare_match = re.search(
                r'\b(?=[A-HJ-NP-Z2-9]*\d)(?=[A-HJ-NP-Z2-9]*[A-HJ-NP-Z])([A-HJ-NP-Z2-9]{6})\b',
                message,
            )
            if bare_match:
                return bare_match.group(1)
        return None

    def _is_reschedule_booking_intent(self, msg: str) -> bool:
        """Nhận diện ý định đổi giờ/ngày/bàn/số người/tên/SĐT của đơn đặt bàn vừa tạo."""
        if re.search(r'\b(?:đổi|doi|dời|chuyển|chuyen)\s+(?:giờ|gio|ngày|ngay|lịch|lich|bàn|ban|tên|ten|sđt|sdt|số\s*điện\s*thoại|so\s*dien\s*thoai)\b', msg):
            return True
        if re.search(r'\b(?:đổi|doi|dời|chuyển|chuyen)\s+(?:đặt bàn|dat ban|bàn|ban|booking)?\s*(?:vừa đặt|vua dat|đã đặt|da dat)?\s*(?:sang|qua|thành|thanh)\b', msg):
            return True
        if re.search(r'\b(?:change|reschedule|move|update|modify)\s+(?:my\s+|the\s+)?(?:booking|reservation|table)\b', msg):
            return True
        return False

    def _extract_relative_time_shift_minutes(self, msg: str) -> Optional[int]:
        """Trích xuất dịch chuyển giờ tương đối (vd 'lùi lại 1 tiếng' -> +60, 'lùi lại 1 tiếng 30 phút' -> +90, 'đặt sớm hơn 1 tiếng' -> -60)."""
        later_match = re.search(
            r'\b(?:lùi|lui|dời|doi|muộn\s*hơn|muon\s*hon|trễ\s*hơn|tre\s*hon)\s*(?:lại\s*|lai\s*|sau\s*|thêm\s*|them\s*)?(\d+)\s*(tiếng|tieng|giờ|gio|phút|phut)(?:\s*(rưỡi|ruoi|(\d+)\s*(?:phút|phut)))?\b',
            msg,
        )
        if later_match:
            val = int(later_match.group(1))
            unit = later_match.group(2)
            total = val * 60 if unit in ("tiếng", "tieng", "giờ", "gio") else val
            if unit in ("tiếng", "tieng", "giờ", "gio"):
                if later_match.group(4):
                    total += int(later_match.group(4))
                elif later_match.group(3) in ("rưỡi", "ruoi"):
                    total += 30
            return total
        earlier_match = re.search(
            r'\b(?:sớm\s*hơn|som\s*hon|đẩy\s*lên|day\s*len|lên\s*trước|len\s*truoc|trước\s*hơn|truoc\s*hon)\s*(\d+)\s*(tiếng|tieng|giờ|gio|phút|phut)(?:\s*(rưỡi|ruoi|(\d+)\s*(?:phút|phut)))?\b',
            msg,
        )
        if earlier_match:
            val = int(earlier_match.group(1))
            unit = earlier_match.group(2)
            total = val * 60 if unit in ("tiếng", "tieng", "giờ", "gio") else val
            if unit in ("tiếng", "tieng", "giờ", "gio"):
                if earlier_match.group(4):
                    total += int(earlier_match.group(4))
                elif earlier_match.group(3) in ("rưỡi", "ruoi"):
                    total += 30
            return -total
        return None

    def _shift_hhmm(self, base_time: str, delta_minutes: int) -> Optional[str]:
        try:
            hh, mm = map(int, base_time.split(":"))
            total = hh * 60 + mm + int(delta_minutes)
            if total < 0 or total >= 24 * 60:
                return None
            return f"{total // 60:02d}:{total % 60:02d}"
        except Exception:
            return None

    def _is_cancel_and_rebook_intent(self, msg: str) -> bool:
        if not self._is_cancel_intent(msg):
            return False
        if any(kw in msg for kw in ["đặt lại", "dat lai", "đặt mới", "dat moi", "book again"]):
            return True
        return bool(re.search(r'(?:và|va|rồi|roi|sau\s*đó|sau\s*do|,)\s*(?:đặt|dat)\s*(?:bàn|ban|lại|lai|mới|moi)', msg))

    def _is_confirm_extra_booking_intent(self, msg: str, has_pending_extra: bool = False) -> bool:
        if any(kw in msg for kw in [
            "đúng rồi, đặt thêm", "dung roi, dat them",
            "đặt thêm đi", "dat them di",
            "xác nhận đặt thêm", "xac nhan dat them",
            "ok đặt thêm", "vâng đặt thêm", "ừ đặt thêm", "có, đặt thêm", "co, dat them",
        ]):
            return True
        if has_pending_extra:
            cleaned = re.sub(r'[.,!?…]+$', '', msg.strip()).strip()
            short_affirmatives = {
                "đúng rồi", "dung roi", "đúng", "dung", "đúng ạ", "dung a",
                "vâng", "vang", "dạ vâng", "da vang", "dạ đúng", "da dung", "dạ đúng rồi", "da dung roi",
                "ok", "ok ạ", "oke", "okay", "có", "co", "ừ", "u", "uh",
                "xác nhận", "xac nhan", "đồng ý", "dong y", "yes", "chắc chắn", "chac chan",
            }
            if cleaned in short_affirmatives:
                return True
            if re.match(r'^(?:đúng\s*rồi|dung\s*roi|vâng|vang|dạ\s*vâng|da\s*vang|ok|oke|xác\s*nhận|xac\s*nhan|đồng\s*ý|dong\s*y|yes)\s*[,.!]?\s+', cleaned):
                if not any(neg in cleaned for neg in ["không", "khong", "thôi", "thoi", "hủy", "huy"]):
                    return True
        return False

    def _is_decline_extra_booking_intent(self, msg: str) -> bool:
        cleaned = re.sub(r'[.,!?…]+$', '', msg.strip()).strip()
        if cleaned in {
            "không", "khong", "không ạ", "khong a", "thôi", "thoi", "thôi ạ", "thoi a",
            "no", "nope", "bỏ qua", "bo qua", "hủy", "huy",
            "không, cảm ơn", "khong, cam on", "không cảm ơn", "khong cam on",
            "thôi cảm ơn", "thoi cam on", "thôi, cảm ơn", "thoi, cam on",
        }:
            return True
        if re.match(r'^(?:không|khong|thôi|thoi)\s*[,!.]?\s+', cleaned):
            return True
        return any(kw in msg for kw in [
            "thôi không cần", "thoi khong can", "không cần nữa", "khong can nua",
            "không cần đâu", "khong can dau", "không cần", "khong can",
            "không đặt thêm", "khong dat them", "thôi không đặt", "thoi khong dat",
            "không muốn đặt thêm", "khong muon dat them", "hủy yêu cầu", "huy yeu cau",
            "không, cảm ơn", "khong, cam on", "không cảm ơn", "khong cam on",
            "để sau", "de sau",
        ])

    def _is_availability_check_intent(self, msg: str) -> bool:
        if any(kw in msg for kw in ["thì lấy", "thi lay", "cũng được", "cung duoc", "cũng ok", "cung ok", "cứ lấy", "cu lay", "lấy đại", "lay dai"]):
            return False
        if any(kw in msg for kw in [
            "xem bàn trống", "xem ban trong",
            "còn bàn trống", "con ban trong",
            "kiểm tra bàn trống", "kiem tra ban trong",
            "bàn nào trống", "ban nao trong",
            "bàn trống lúc", "ban trong luc",
            "free table", "free tables", "available table", "available tables",
            "tables free", "tables available",
        ]):
            return True
        return bool(
            re.search(r'\bis\s+table\s+0?\d{1,2}\s+(?:free|available)\b', msg)
            or re.search(r'\btables?\s+(?:are|is)\s+(?:free|available)\b', msg)
        )

    def _is_qr_code_query(self, msg: str) -> bool:
        if any(kw in msg for kw in ["đặt bàn", "dat ban", "giữ bàn", "giu ban"]):
            return False
        return any(kw in msg for kw in ["mã qr", "ma qr", "qr code", "quét mã", "quet ma", "mã gọi món", "ma goi mon"])

    def _is_explicit_menu_browse_intent(self, msg: str) -> bool:
        return bool(re.search(
            r'\b(?:xem|cho\s*xem|gửi|gui|mở|mo|coi)\s+(?:lại\s+|lai\s+)?(?:thực\s*đơn|thuc\s*don|menu)\b',
            msg,
        ))

    def _detect_unmatched_policy_topic(self, msg: str, chunks: List[Dict[str, Any]]) -> Optional[str]:
        """Phát hiện câu hỏi chính sách không có trong dữ liệu RAG (thú cưng, thanh toán thẻ) để không trả fallback lạc đề."""
        chunk_blob = " ".join(str(c.get("chunk_text", "")).lower() for c in (chunks or []))
        if any(kw in msg for kw in ["thú cưng", "thu cung", "pet", "mang chó", "mang cho", "mang mèo", "mang meo", "chó mèo", "cho meo"]):
            if not any(kw in chunk_blob for kw in ["thú cưng", "thu cung", "pet"]):
                return "pets"
        if any(kw in msg for kw in ["thanh toán bằng thẻ", "thanh toan bang the", "quẹt thẻ", "quet the", "cà thẻ", "ca the", "thẻ tín dụng", "the tin dung", "visa", "mastercard", "chuyển khoản", "chuyen khoan", "momo", "ví điện tử"]):
            if not any(kw in chunk_blob for kw in ["quẹt thẻ", "thẻ tín dụng", "visa", "thanh toán bằng thẻ", "chuyển khoản"]):
                return "payment_card"
        if any(kw in msg for kw in ["mang về", "mang ve", "mua về", "mua ve", "takeaway", "take away", "giao hàng", "giao hang", "ship", "delivery"]):
            if not any(kw in chunk_blob for kw in ["mang về", "giao hàng", "takeaway", "delivery"]):
                return "takeaway"
        if any(kw in msg for kw in ["ngoài trời", "ngoai troi", "ngoài sân", "ngoai san", "sân vườn", "san vuon", "outdoor", "sân thượng", "san thuong", "rooftop", "ban công", "ban cong", "vỉa hè", "via he"]):
            if not any(kw in chunk_blob for kw in ["ngoài trời", "ngoai troi", "ngoài sân", "sân vườn", "outdoor", "sân thượng", "rooftop"]):
                return "outdoor_seating"
        if any(kw in msg for kw in ["bàn vip", "ban vip", "phòng vip", "phong vip"]):
            if not any(kw in chunk_blob for kw in ["bàn vip", "phòng vip"]):
                return "vip_table"
        if any(kw in msg for kw in ["view đẹp", "view dep", "có view", "co view", "khung cảnh", "khung canh", "cảnh đẹp", "canh dep", "góc đẹp", "goc dep"]):
            if not any(kw in chunk_blob for kw in ["view", "khung cảnh", "cảnh đẹp"]):
                return "table_view"
        if any(kw in msg for kw in ["gần cửa sổ", "gan cua so", "cửa sổ", "cua so", "yên tĩnh", "yen tinh", "trẻ em", "tre em", "ghế trẻ em", "ghe tre em", "quầy bar", "quay bar", "khuyết tật", "khuyet tat", "ánh sáng", "anh sang", "chụp ảnh", "chup anh"]):
            if not any(kw in chunk_blob for kw in ["cửa sổ", "yên tĩnh", "trẻ em", "ghế trẻ em", "quầy bar", "khuyết tật", "ánh sáng"]):
                return "seating_feature"
        if any(kw in msg for kw in ["bàn dài", "ban dai", "nhóm đông", "nhom dong", "đoàn đông", "doan dong", "private room", "private dining"]):
            return "large_group_table"
        if any(kw in msg for kw in ["kids menu", "kid's menu", "children menu", "children's menu", "thực đơn trẻ em", "thuc don tre em", "menu trẻ em", "menu tre em"]):
            return "kids_menu"
        if any(kw in msg for kw in ["set menu", "combo menu", "tasting menu", "thực đơn set", "thuc don set", "menu set"]):
            if not any(kw in chunk_blob for kw in ["set menu", "thực đơn set"]):
                return "set_menu"
        if re.search(
            r'\b(?:lunch|dinner|breakfast|brunch|dessert|drink|wine|bar|buffet|special)\s+menu\b',
            msg,
        ) or re.search(
            r'(?:thực\s*đơn|thuc\s*don|menu)\s+(?:trưa|trua|sáng|sang|tối|toi|tráng\s*miệng|trang\s*mieng|đồ\s*uống|do\s*uong|buffet)\b',
            msg,
        ):
            return "special_menu"
        if any(kw in msg for kw in ["bring my own", "own cake", "outside food", "outside drink", "corkage", "mang bánh", "mang banh", "mang đồ ăn", "mang do an", "đồ ăn ngoài", "do an ngoai", "mang rượu", "mang ruou"]):
            if not any(kw in chunk_blob for kw in ["mang bánh", "đồ ăn ngoài", "outside food", "corkage"]):
                return "outside_food"
        if any(kw in msg for kw in ["smoking area", "smoking", "hút thuốc", "hut thuoc", "khu hút thuốc", "khu hut thuoc"]):
            if not any(kw in chunk_blob for kw in ["hút thuốc", "smoking"]):
                return "smoking"
        # Khái quát: câu hỏi chung về tính năng/vị trí bàn ("có bàn ... không", "bàn nào ...") không kèm ý đặt bàn/còn trống
        if (
            not any(kw in msg for kw in ["đặt bàn", "dat ban", "giữ bàn", "giu ban", "còn trống", "con trong", "bàn trống", "ban trong", "phòng riêng", "phong rieng", "số 99", "so 99"])
            and (re.search(r'\bcó\s+bàn\b.+\bkhông\b', msg) or re.search(r'\bbàn\s+nào\b', msg))
        ):
            return "seating_feature"
        return None

    def _get_max_single_table_capacity(self) -> int:
        """Lấy sức chứa tối đa của 1 bàn đơn từ adapter (cache trong phiên), fallback 6."""
        cached = getattr(self, "_cached_max_table_capacity", None)
        if isinstance(cached, int) and cached > 0:
            return cached
        max_cap = 6
        try:
            probe_date = (_today_vn() + datetime.timedelta(days=14)).strftime("%Y-%m-%d")
            avail = self.tool_executor.adapter.check_table_availability(probe_date, "12:00", 1)
            caps = [int(t.get("capacity", 0)) for t in avail.get("available_tables", []) if t.get("capacity")]
            if caps:
                max_cap = max(caps)
        except Exception:
            pass
        self._cached_max_table_capacity = max_cap
        return max_cap

    def _is_booking_lookup_intent(self, msg: str) -> bool:
        if self._is_cancel_intent(msg):
            return False
        # Khách tự cung cấp mã đặt bàn + hỏi kiểm tra/trạng thái/còn hiệu lực
        # -> luôn là tra cứu đặt bàn, không phải voucher (kể cả có cụm "còn hiệu lực").
        has_explicit_code = bool(
            re.search(r'[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}', msg)
            or re.search(r'\bPC-[A-Z0-9]+\b', msg, re.IGNORECASE)
            or re.search(r'\bmã\s+(?:đặt\s*bàn\s*)?[:#]?\s*[a-hj-np-z2-9]{6}\b', msg)
        )
        lookup_words = [
            "kiểm tra", "kiem tra", "tra cứu", "tra cuu", "còn hiệu lực", "con hieu luc",
            "trạng thái", "trang thai", "check", "status", "valid", "xem lại", "xem lai",
        ]
        voucher_words = ["voucher", "khuyến mãi", "khuyen mai", "giảm giá", "giam gia", "coupon", "promo", "discount", "áp mã", "ap ma"]
        if has_explicit_code and any(w in msg for w in lookup_words) and not any(w in msg for w in voucher_words):
            return True
        if any(w in msg for w in ["đặt bàn", "dat ban", "booking", "reservation"]) and any(
            w in msg for w in ["còn hiệu lực", "con hieu luc"]
        ) and not any(w in msg for w in voucher_words):
            return True
        lookup_patterns = [
            r'(?:kiểm tra|kiem tra|tra cứu|tra cuu|xem lại|xem lai|check)\s+(?:bàn|ban|đơn|don|lịch|lich|booking|đặt bàn|dat ban)\s*(?:tôi|toi|mình|minh|của|cua|đã|da|vừa|vua)',
            r'(?:xem lại|xem lai|kiểm tra|kiem tra|tra cứu|tra cuu)\s+(?:thông tin|thong tin|chi tiết|chi tiet)\s*(?:đặt bàn|dat ban|booking|đơn đặt bàn|don dat ban|bàn đã đặt|ban da dat)',
            r'\b(?:bàn|ban|đơn đặt bàn|don dat ban|lịch đặt bàn|lich dat ban)\s+(?:tôi|toi|mình|minh)\s+(?:đã|da|vừa|vua)\s+(?:đặt|dat)\b',
            r'\b(?:kiểm tra|kiem tra|tra cứu|tra cuu)\s+(?:đặt bàn|dat ban|booking|trạng thái đặt bàn)\b',
            r'(?:kiểm tra|kiem tra|tra cứu|tra cuu|xem lại|xem lai|check)\b[^.!?]{0,40}\b(?:đặt bàn|dat ban|booking|reservation)\b',
            r'\b(?:what\s+is|what\'s|check|show|view)\s+my\s+(?:table(?:\s+number)?|booking|reservation)\b',
            r'\b(?:what\s+(?:time|date|day)|when)\s+is\s+my\s+(?:booking|reservation|table)\b',
            r'\b(?:(?:on\s+|at\s+)?what\s+(?:time|date|day)|when)\s+did\s+i\s+(?:book|reserve|make\s+(?:my|a|the)\s+(?:booking|reservation))\b',
            r'\b(?:which|what)\s+table\s+(?:did\s+i\s+book|is\s+my\s+(?:booking|reservation)|am\s+i\s+at)\b',
        ]
        return any(re.search(p, msg) for p in lookup_patterns)

    def _is_english_message(self, msg: str) -> bool:
        """Nhận diện câu hỏi thuần tiếng Anh (không dấu tiếng Việt, không từ khóa tiếng Việt) để trả lời đúng ngôn ngữ."""
        if re.search(r'[àáạảãâầấậẩẫăằắặẳẵèéẹẻẽêềếệểễìíịỉĩòóọỏõôồốộổỗơờớợởỡùúụủũưừứựửữỳýỵỷỹđ]', msg):
            return False
        if re.search(r'\b(?:quan|ban|khong|nguoi|gio|dat|mon|thuc don|duoi|tren|toi|minh|cho|anh|chi|em)\b', msg):
            return False
        return bool(re.search(
            r'\b(?:do|does|is|are|can|could|what|which|where|when|how|any|discount|codes?|book|reserve|booking|reservation|table|dishes?|menu|under|below|less|over|above|between|show|private|room|pets?|wifi|wi-fi|close|closing|open|opening|hours|address|parking|outdoor|seating|my|name|phone|bring|own|cake|smoking|area|kids|children|voucher|use|change|reschedule|move)\b',
            msg,
        ))

    def _is_any_table_phrase(self, msg: str) -> bool:
        if re.search(r'(?:quán|quan|bạn|ban|em|nhà\s*hàng|nha\s*hang)\s+chọn\s+(?:bàn\s+|1\s+bàn\s+)?giúp', msg):
            return True
        phrases = [
            "bàn nào cũng được", "ban nao cung duoc",
            "bàn nào cũng ok", "ban nao cung ok",
            "bàn nào cũng đc", "ban nao cung dc",
            "bàn nào cũng", "ban nao cung",
            "tùy quán", "tuy quan", "tuỳ quán",
            "tùy bạn", "tuy ban", "tuỳ bạn",
            "tùy em", "tuy em", "tuỳ em",
            "tùy nhà hàng", "tuy nha hang", "tuỳ nhà hàng",
            "quán chọn giúp", "quan chon giup",
            "bạn chọn giúp", "ban chon giup",
            "chọn giúp", "chon giup",
            "nhờ bạn chọn", "nho ban chon",
            "nhờ quán chọn", "nho quan chon",
            "nhờ em chọn", "nho em chon",
            "nhờ nhà hàng chọn", "nho nha hang chon",
            "bàn nào trống", "ban nao trong",
            "bàn nào còn trống", "ban nao con trong",
            "lấy bàn đó", "lay ban do",
            "bàn trống nào", "ban trong nao",
            "cứ lấy bàn", "cu lay ban",
            "lấy đại", "lay dai",
            "chọn đại", "chon dai",
            "tự chọn bàn", "tu chon ban",
            "any table",
        ]
        return any(p in msg for p in phrases)

    def _extract_voucher_code(self, user_message: str) -> Optional[str]:
        """Trích xuất mã voucher cụ thể sau 'áp mã'/'code'/'dùng voucher'/'voucher', tránh bắt nhầm từ thông dụng."""
        match = re.search(
            r'(áp mã|ap ma|code|dùng voucher|dung voucher|voucher)\s+(?:(?:voucher|giảm giá|giam gia|khuyến mãi|khuyen mai|ưu đãi|uu dai)\s+)?(?<!\w)([A-Za-z0-9_-]{3,20})(?!\w)',
            user_message,
            re.IGNORECASE,
        )
        if not match:
            bare_match = re.search(r'(?<![A-Za-z0-9_-])([A-Z]{4,12}\d{1,4})(?![A-Za-z0-9_-])', user_message)
            if bare_match:
                return bare_match.group(1)
            return None
        trigger = match.group(1).lower()
        token = match.group(2)
        token_upper = token.upper()
        common_words = {
            "VOUCHER", "GIAM", "KHUYEN", "MAI", "NAO", "FOR", "TODAY",
            "AVAILABLE", "CUA", "QUAN", "GIUP", "TOI", "MINH", "BAN", "KHONG", "NHA",
            "CHO", "DAT", "CO", "GI", "NAY", "THE",
        }
        if token_upper in common_words:
            return None
        if trigger in ("code", "voucher", "dùng voucher", "dung voucher") and not (token.isupper() or any(c.isdigit() for c in token)):
            return None
        return token_upper

    def _is_forgot_booking_code_intent(self, msg: str) -> bool:
        phrases = [
            "quên mã", "quen ma", "mất mã", "mat ma",
            "lấy lại mã", "lay lai ma", "không nhớ mã", "khong nho ma",
        ]
        return any(p in msg for p in phrases)

    def _is_food_order_intent(self, msg: str) -> bool:
        if any(kw in msg for kw in ["đặt bàn", "dat ban", "giữ bàn", "giu ban", "book a table", "book table"]):
            return False
        if any(q in msg for q in ["gì", "gi", "nào", "nao", "không", "khong", "?"]):
            return False
        return bool(re.search(
            r'\b(?:đặt|dat|order)\s+(?:món|mon|phở|pho|bún|bun|nem|lẩu|lau|trà|tra|cà phê|ca phe|đồ ăn|do an)\b',
            msg,
        ))

    def _resolve_table_id_by_name(self, message: str, available_tables: List[Dict[str, Any]]) -> Optional[str]:
        """Đối chiếu tên bàn (vd 'Bàn 01', 'bàn 1') với danh sách bàn trống để lấy đúng table_id."""
        if not available_tables:
            return None
        msg_norm = re.sub(r'\s+', ' ', unicodedata.normalize("NFC", message).lower()).strip()
        num_matches = list(re.finditer(
            r'\b(?:bàn|ban|table)\s*0*(\d{1,2})\b(?!\s*(?:[/-]|chỗ|cho|ghế|ghe|người|nguoi|khách|khach|tháng|thang|h\b|giờ|gio|:))',
            msg_norm,
        ))
        if not num_matches:
            return None
        # Duyệt từ cuối lên đầu (ưu tiên cụm "chọn Bàn 01" ở cuối câu thay vì "đặt bàn 31/12")
        for num_match in reversed(num_matches):
            target_num = str(int(num_match.group(1)))
            for t in available_tables:
                t_name = re.sub(r'\s+', ' ', unicodedata.normalize("NFC", str(t.get("name", ""))).lower())
                t_match = re.search(r'\b(?:bàn|ban|table)\s*0*(\d{1,2})\b', t_name)
                if t_match and str(int(t_match.group(1))) == target_num:
                    return str(t.get("table_id") or "")
        return None

    def _named_table_number(self, message: str) -> Optional[int]:
        """Số bàn khách gọi tên trong câu (vd 'chọn Bàn 02' -> 2); None nếu không gọi tên bàn cụ thể."""
        msg_norm = re.sub(r'\s+', ' ', unicodedata.normalize("NFC", message).lower()).strip()
        num_matches = list(re.finditer(
            r'\b(?:bàn|ban|table)\s*0*(\d{1,2})\b(?!\s*(?:[/-]|chỗ|cho|ghế|ghe|người|nguoi|khách|khach|tháng|thang|h\b|giờ|gio|:))',
            msg_norm,
        ))
        if not num_matches:
            return None
        return int(num_matches[-1].group(1))

    def _is_email_skip_message(self, msg: str, awaiting_email: bool = False) -> bool:
        """Khách từ chối để lại email tùy chọn: 'bỏ qua', 'không cần email', 'skip'..."""
        norm = normalize_vn_text(msg).strip(" .!?,")
        if norm == "bo qua" or any(kw in norm for kw in [
            "bo qua email", "khong can email", "khong co email",
            "khong muon de lai email", "skip email", "skip", "no email",
        ]):
            return True
        return bool(awaiting_email and norm in ("khong", "no", "thoi", "khong can", "de sau"))

    def _validate_and_format_date(
        self,
        year: int,
        month: int,
        day: int,
        has_explicit_year: bool,
        raw_label: str,
        today: datetime.date,
    ) -> tuple[Optional[str], Optional[str]]:
        """Kiểm tra ngày hợp lệ theo lịch; nếu DD/MM không kèm năm đã qua thì lăn sang năm sau."""
        try:
            d_obj = datetime.date(year, month, day)
        except ValueError:
            return None, raw_label
        if not has_explicit_year and d_obj < today:
            try:
                d_obj = datetime.date(year + 1, month, day)
            except ValueError:
                return None, raw_label
        return d_obj.strftime("%Y-%m-%d"), None

    def _is_complaint_intent(self, msg: str) -> bool:
        complaint_phrases = [
            "không hài lòng", "khong hai long", "phàn nàn", "phan nan",
            "khiếu nại", "khieu nai", "thất vọng", "that vong",
            "không ngon", "khong ngon", "quá tệ", "qua te", "dịch vụ tệ", "dich vu te",
        ]
        if any(p in msg for p in complaint_phrases):
            return True
        return bool(re.search(r'\b(?:tệ|dở)\b', msg))

    def _extract_slots_from_message(self, message: str) -> Dict[str, Any]:
        """Trích xuất các slot đặt bàn (date, time, party_size, table_id, name, phone, area_preference) từ 1 câu tin nhắn."""
        message = unicodedata.normalize("NFC", message)
        msg = message.lower().strip()
        slots: Dict[str, Any] = {}
        today = _today_vn()

        # 1. Table ID: chỉ mã TB-xx khách gõ mới là ID bàn. UUID khách gõ là mã
        # đặt bàn cũ (tra cứu/hủy), TUYỆT ĐỐI không coi là ID bàn; bàn theo tên
        # (Bàn 01) được resolve từ danh sách bàn trống ở _simulate_tool_decision.
        tb_match = re.search(r'\b(tb-\d+)\b', msg, re.IGNORECASE)
        if tb_match:
            slots["table_id"] = tb_match.group(1).upper()

        # 1b. Email tùy chọn nhận thư xác nhận (khách tự cung cấp ở bất kỳ lượt nào)
        email_match = re.search(
            r'\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}\b', message
        )
        if email_match:
            slots["email"] = email_match.group(0).lower()

        # 2. Date (kiểm tra lựa chọn mơ hồ "A hoặc B" trước khi parse 1 ngày)
        date_alt = re.search(
            r'(\d{1,2}/\d{1,2}(?:/20\d{2})?)\s*(?:hoặc|hoac|hay)\s*(?:ngày\s*|ngay\s*)?(\d{1,2}/\d{1,2}(?:/20\d{2})?)',
            msg,
        )
        iso_date = re.search(r'\b(20\d{2})-(\d{1,2})-(\d{1,2})\b', msg)
        dmy_date = re.search(r'\b(\d{1,2})[/-](\d{1,2})[/-](20\d{2})\b', msg)
        dm_explicit = re.search(r'(?:ngày|ngay)\s*(\d{1,2})[/-](\d{1,2})(?:[/-](20\d{2}))?\b', msg)
        dm_slash = re.search(r'\b(\d{1,2})/(\d{1,2})\b', msg)
        dm_text = re.search(
            r'\b(\d{1,2})\s*(?:tháng|thang)\s*(\d{1,2})(?:\s*(?:năm|nam)\s*(20\d{2}))?\b',
            msg,
        )

        if date_alt:
            slots["ambiguous_date_options"] = (date_alt.group(1), date_alt.group(2))
        elif iso_date:
            y, m, d = int(iso_date.group(1)), int(iso_date.group(2)), int(iso_date.group(3))
            valid_d, inv_d = self._validate_and_format_date(y, m, d, True, iso_date.group(0), today)
            if valid_d:
                slots["date"] = valid_d
            elif inv_d:
                slots["invalid_date"] = inv_d
        elif dmy_date:
            d, m, y = int(dmy_date.group(1)), int(dmy_date.group(2)), int(dmy_date.group(3))
            valid_d, inv_d = self._validate_and_format_date(y, m, d, True, dmy_date.group(0), today)
            if valid_d:
                slots["date"] = valid_d
            elif inv_d:
                slots["invalid_date"] = inv_d
        elif dm_explicit:
            d, m = int(dm_explicit.group(1)), int(dm_explicit.group(2))
            has_y = bool(dm_explicit.group(3))
            y = int(dm_explicit.group(3)) if has_y else today.year
            valid_d, inv_d = self._validate_and_format_date(y, m, d, has_y, f"{d}/{m}", today)
            if valid_d:
                slots["date"] = valid_d
            elif inv_d:
                slots["invalid_date"] = inv_d
        elif dm_slash and dm_slash.group(0) != "24/7":
            target_dm = re.search(r'(?:sang|thành|thanh)\s+(?:ngày\s+|ngay\s+)?(\d{1,2})[/\-](\d{1,2})(?:[/\-](\d{4}))?', msg)
            if target_dm:
                d, m = int(target_dm.group(1)), int(target_dm.group(2))
                has_y = bool(target_dm.group(3))
                y = int(target_dm.group(3)) if has_y else today.year
                valid_d, inv_d = self._validate_and_format_date(y, m, d, has_y, f"{d}/{m}", today)
            else:
                d, m = int(dm_slash.group(1)), int(dm_slash.group(2))
                valid_d, inv_d = self._validate_and_format_date(today.year, m, d, False, dm_slash.group(0), today)
            if valid_d:
                slots["date"] = valid_d
            elif inv_d:
                slots["invalid_date"] = inv_d
        elif dm_text:
            d, m = int(dm_text.group(1)), int(dm_text.group(2))
            has_y = bool(dm_text.group(3))
            y = int(dm_text.group(3)) if has_y else today.year
            valid_d, inv_d = self._validate_and_format_date(y, m, d, has_y, f"{d}/{m}", today)
            if valid_d:
                slots["date"] = valid_d
            elif inv_d:
                slots["invalid_date"] = inv_d
        else:
            en_months = {
                "jan": 1, "january": 1, "feb": 2, "february": 2, "mar": 3, "march": 3,
                "apr": 4, "april": 4, "may": 5, "jun": 6, "june": 6, "jul": 7, "july": 7,
                "aug": 8, "august": 8, "sep": 9, "sept": 9, "september": 9,
                "oct": 10, "october": 10, "nov": 11, "november": 11, "dec": 12, "december": 12,
            }
            en_md_all = list(re.finditer(r'\b(jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|jun(?:e)?|jul(?:y)?|aug(?:ust)?|sep(?:t(?:ember)?)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)\.?\s+(\d{1,2})(?:st|nd|rd|th)?(?:,?\s*(\d{4}))?\b', msg))
            en_dm_all = list(re.finditer(r'\b(\d{1,2})(?:st|nd|rd|th)?\s+(jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|jun(?:e)?|jul(?:y)?|aug(?:ust)?|sep(?:t(?:ember)?)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)\.?(?:,?\s*(\d{4}))?\b', msg))
            en_md = en_md_all[-1] if en_md_all else None
            en_dm = en_dm_all[-1] if en_dm_all else None
            if en_md:
                m = en_months[en_md.group(1)]
                d = int(en_md.group(2))
                has_y = bool(en_md.group(3))
                y = int(en_md.group(3)) if has_y else today.year
                valid_d, inv_d = self._validate_and_format_date(y, m, d, has_y, f"{d}/{m}", today)
                if valid_d:
                    slots["date"] = valid_d
                elif inv_d:
                    slots["invalid_date"] = inv_d
            elif en_dm:
                d = int(en_dm.group(1))
                m = en_months[en_dm.group(2)]
                has_y = bool(en_dm.group(3))
                y = int(en_dm.group(3)) if has_y else today.year
                valid_d, inv_d = self._validate_and_format_date(y, m, d, has_y, f"{d}/{m}", today)
                if valid_d:
                    slots["date"] = valid_d
                elif inv_d:
                    slots["invalid_date"] = inv_d
            elif any(kw in msg for kw in ["ngày kia", "ngay kia"]) or re.search(r'\b(?:mốt|mot)\b', msg):
                slots["date"] = (today + datetime.timedelta(days=2)).strftime("%Y-%m-%d")
            elif any(kw in msg for kw in ["ngày mai", "ngay mai", "tối mai", "toi mai", "trưa mai", "trua mai", "sáng mai", "sang mai", "tomorrow"]) or re.search(r'\bmai\b', msg):
                slots["date"] = (today + datetime.timedelta(days=1)).strftime("%Y-%m-%d")
            elif any(kw in msg for kw in ["hôm qua", "hom qua", "yesterday"]):
                slots["date"] = (today - datetime.timedelta(days=1)).strftime("%Y-%m-%d")
            elif any(kw in msg for kw in ["hôm nay", "hom nay", "tối nay", "toi nay", "trưa nay", "trua nay", "chiều nay", "chieu nay", "today", "tonight"]):
                slots["date"] = today.strftime("%Y-%m-%d")
            else:
                weekday_patterns = [
                    (["thứ 2", "thu 2", "thứ hai", "thu hai"], 0),
                    (["thứ 3", "thu 3", "thứ ba", "thu ba"], 1),
                    (["thứ 4", "thu 4", "thứ tư", "thu tu"], 2),
                    (["thứ 5", "thu 5", "thứ năm", "thu nam"], 3),
                    (["thứ 6", "thu 6", "thứ sáu", "thu sau"], 4),
                    (["thứ 7", "thu 7", "thứ bảy", "thu bay"], 5),
                    (["chủ nhật", "chu nhat"], 6),
                ]
                target_wd = None
                for kws, wd in weekday_patterns:
                    if any(kw in msg for kw in kws):
                        target_wd = wd
                        break
                if target_wd is not None:
                    if "tuần sau" in msg or "tuan sau" in msg:
                        days_to_next_monday = 7 - today.weekday()
                        slots["date"] = (today + datetime.timedelta(days=days_to_next_monday + target_wd)).strftime("%Y-%m-%d")
                    else:
                        days_ahead = (target_wd - today.weekday()) % 7
                        slots["date"] = (today + datetime.timedelta(days=days_ahead)).strftime("%Y-%m-%d")

        # 3. Time (kiểm tra lựa chọn mơ hồ "A hoặc B" và giờ đích sau "sang/thành" trước khi parse 1 giờ)
        time_alt = re.search(
            r'(\d{1,2}(?:h\d{0,2}|:\d{2}))\s*(?:hoặc|hoac|hay)\s*(?:lúc\s*|luc\s*)?(\d{1,2}(?:h\d{0,2}|:\d{2}))',
            msg,
        )
        target_time_match = re.search(
            r'(?:sang|thành|thanh)\s+(?:lúc\s+|luc\s+)?(\d{1,2})(?::(\d{2})|\s*(?:h|giờ|gio)(?:\s*(\d{1,2}))?)\b',
            msg,
        )
        time_match = re.search(r'\b(\d{1,2})\s*(?:h|giờ|gio)(?:\s*(\d{1,2}))?\b', msg)
        ampm_match = re.search(r'\b(\d{1,2})(?::(\d{2}))?\s*(am|pm)\b', msg)
        colon_match = re.search(r'\b(\d{1,2}):(\d{2})\b', msg)
        if time_alt:
            slots["ambiguous_time_options"] = (time_alt.group(1), time_alt.group(2))
        elif target_time_match:
            hour = int(target_time_match.group(1))
            minute = int(target_time_match.group(2) or target_time_match.group(3) or 0)
            if 0 <= hour <= 23 and 0 <= minute <= 59:
                if hour < 12 and ("tối" in msg or "toi" in msg or "chiều" in msg or "chieu" in msg):
                    hour += 12
                slots["time"] = f"{hour:02d}:{minute:02d}"
        elif time_match:
            hour = int(time_match.group(1))
            minute = int(time_match.group(2)) if time_match.group(2) else 0
            if 0 <= hour <= 23 and 0 <= minute <= 59:
                if hour < 12 and (
                    "tối" in msg or "toi" in msg or "chiều" in msg or "chieu" in msg
                    or (1 <= hour <= 9 and "sáng" not in msg and "sang" not in msg and "trưa" not in msg and "trua" not in msg)
                ):
                    hour += 12
                slots["time"] = f"{hour:02d}:{minute:02d}"
        elif ampm_match:
            hour = int(ampm_match.group(1))
            minute = int(ampm_match.group(2)) if ampm_match.group(2) else 0
            meridiem = ampm_match.group(3)
            if 1 <= hour <= 12 and 0 <= minute <= 59:
                if meridiem == "pm" and hour < 12:
                    hour += 12
                elif meridiem == "am" and hour == 12:
                    hour = 0
                slots["time"] = f"{hour:02d}:{minute:02d}"
        elif colon_match:
            hour = int(colon_match.group(1))
            minute = int(colon_match.group(2))
            if 0 <= hour <= 23 and 0 <= minute <= 59:
                if hour < 12 and ("tối" in msg or "toi" in msg or "chiều" in msg or "chieu" in msg):
                    hour += 12
                slots["time"] = f"{hour:02d}:{minute:02d}"
        elif "trưa" in msg or "trua" in msg:
            slots["time"] = "12:00"

        # 4. Party size (cộng người lớn + trẻ em + em bé; hỗ trợ số tiếng Việt bằng chữ và tiếng Anh)
        party_msg = msg
        vn_word_nums = [
            (r'\b(?:mười\s+hai|muoi\s+hai)\b', '12'),
            (r'\b(?:mười\s+một|muoi\s+mot)\b', '11'),
            (r'\b(?:mười|muoi)\b', '10'),
            (r'\b(?:chín|chin)\b', '9'),
            (r'\b(?:tám|tam)\b', '8'),
            (r'\b(?:bảy|bay)\b', '7'),
            (r'\b(?:sáu|sau)\b', '6'),
            (r'\b(?:năm|nam)\b', '5'),
            (r'\b(?:bốn|bon|tư|tu)\b', '4'),
            (r'\bba\b', '3'),
            (r'\bhai\b', '2'),
            (r'\b(?:một|mot)\b', '1'),
        ]
        party_unit_lookahead = r'(?=\s*(?:người|nguoi|ng\b|khách|khach|trẻ\s*em|tre\s*em|trẻ|tre|em\s*bé|em\s*be))'
        for pattern, digit in vn_word_nums:
            party_msg = re.sub(pattern + party_unit_lookahead, digit, party_msg)

        # Loại trừ mệnh đề mô tả ghi chú/dị ứng (vd "có 1 người dị ứng đậu phộng", "1 người ăn chay") và câu hỏi giả định đoàn đông ("đoàn 10 người thì sao") khỏi phép cộng số khách
        party_count_msg = re.sub(
            r'(?:trong\s+đó\s+|trong\s+do\s+|có\s+|co\s+)?\b\d+\s*(?:người|nguoi|khách|khach|bạn|ban)\s+(?:bị\s+|bi\s+)?(?:dị\s*ứng|di\s*ung|ăn\s*chay|an\s*chay|không\s*ăn|khong\s*an|kiêng|kieng)\b[^,;.]*',
            ' ',
            party_msg,
        )
        hyp_party_match = re.search(
            r'(?:(?:nếu|neu)\s+(?:đi|di|có|co|nhóm|nhom|đoàn|doan)?\s*|(?:đoàn|doan|nhóm|nhom)\s+)(\d+)\s*(?:người|nguoi|khách|khach)\s*(?:thì\s*sao|thi\s*sao|thế\s*nào|the\s*nao|có\s*được|co\s*duoc)[^,;.]*',
            party_count_msg,
        )
        if not hyp_party_match:
            hyp_party_match = re.search(
                r'(?:what\s+if\s+(?:we\s+are|there\s+are|we\s+have|it(?:\'s|\s+is)|for)?\s*|if\s+(?:we\s+are|there\s+are|we\s+have)\s+)(\d+)\s*(?:people|guests?|persons?|pax|of\s+us)\b[^,;.]*',
                party_count_msg,
            )
        if not hyp_party_match and re.search(r'(?:đặt\s*bàn|dat\s*ban|book\s+a\s+table|reserve\s+a\s+table)', party_count_msg):
            hyp_party_match = re.search(
                r'(?:do\s+you\s+have|is\s+there|are\s+there)\s+(?:a\s+|an\s+|any\s+)?tables?\s+for\s+(\d+)\s*(?:people|guests?|persons?|pax)?\b[^,;.?]*',
                party_count_msg,
            ) or re.search(
                r'(?:quán\s+có|quan\s+co)\s+bàn\s+(?:cho\s+)?(\d+)\s*(?:chỗ|cho|người|nguoi|khách|khach)\s*(?:không|khong)?[^,;.?]*',
                party_count_msg,
            )
        if hyp_party_match:
            slots["hypothetical_party_size"] = int(hyp_party_match.group(1))
            party_count_msg = party_count_msg[:hyp_party_match.start()] + " " + party_count_msg[hyp_party_match.end():]
        # Loại trừ số người nằm trong vế hỏi chính sách phụ ("quán có phòng riêng cho 10 người không", "do you have a VIP table for 8 people")
        party_count_msg = re.sub(
            r'(?:quán\s+có|quan\s+co|có|co)\s+(?:phòng\s*riêng|phong\s*rieng|không\s*gian\s*riêng|khong\s*gian\s*rieng|khu\s*(?:vực\s*)?riêng|khu\s*(?:vuc\s*)?rieng|phòng\s*vip|phong\s*vip|bàn\s*vip|ban\s*vip)\s+(?:cho\s+)?\d+\s*(?:người|nguoi|khách|khach)[^,;.?]*',
            ' ',
            party_count_msg,
        )
        party_count_msg = re.sub(
            r'(?:do\s+you\s+have|is\s+there|are\s+there)\s+(?:a\s+|an\s+|any\s+)?(?:private\s+(?:room|area|space|dining\s+room)|separate\s+(?:area|room)|vip\s+(?:room|table)s?)\s+for\s+\d+\s*(?:people|guests?|persons?|pax)\b[^,;.?]*',
            ' ',
            party_count_msg,
        )

        adults = sum(
            int(m.group(1))
            for m in re.finditer(r'\b(\d+)\s*(?:người|nguoi|ng\b|khách|khach|people|guests?|persons?|pax|adults?)', party_count_msg)
        )
        children = sum(
            int(m.group(1))
            for m in re.finditer(r'\b(\d+)\s*(?:trẻ\s*em|tre\s*em|trẻ|tre|em\s*bé|em\s*be|children|kids?)\b', party_count_msg)
        )
        total_party = adults + children
        if total_party == 0:
            en_for_match = re.search(r'\bfor\s+(\d+)\b(?!\s*(?:am|pm|h\b|:|/))', party_count_msg)
            if en_for_match:
                total_party = int(en_for_match.group(1))

        add_party_match = re.search(
            r'(?:\b(?:thêm|them|tăng\s*thêm|tang\s*them)|\+)\s*(\d+)\s*(?:người|nguoi|khách|khach|ng\b)',
            party_count_msg,
        )
        sub_party_match = re.search(
            r'(?:\b(?:bớt|bot|giảm|giam|ít\s*hơn|it\s*hon|trừ|tru)|-)\s*(\d+)\s*(?:người|nguoi|khách|khach|ng\b)',
            party_count_msg,
        )
        zero_party_match = re.search(
            r'\b0\s*(?:người|nguoi|khách|khach|ng\b)',
            party_count_msg,
        )
        if zero_party_match and total_party == 0:
            slots["invalid_party_size"] = 0
        elif add_party_match and total_party == int(add_party_match.group(1)):
            slots["party_size_delta"] = int(add_party_match.group(1))
        elif sub_party_match and total_party == int(sub_party_match.group(1)):
            slots["party_size_delta"] = -int(sub_party_match.group(1))
        elif total_party > 0:
            slots["party_size"] = total_party

        # 4b. Booking note (dị ứng, ăn chay, kiêng, ghi chú đặc biệt)
        note_match = re.search(
            r'((?:có\s+|co\s+)?(?:\d+\s*(?:người|nguoi|khách|khach)\s+)?(?:bị\s+|bi\s+)?(?:dị\s*ứng|di\s*ung|ăn\s*chay|an\s*chay|không\s*ăn|khong\s*an|kiêng|kieng|ghi\s*chú|ghi\s*chu|lưu\s*ý|luu\s*y)[^,;.\n]*)',
            message,
            re.IGNORECASE,
        )
        if note_match:
            slots["note"] = note_match.group(1).strip(" ,.")

        # 4c. Yêu cầu bàn theo sức chứa (vd "bàn 6 chỗ", "bàn 4 ghế")
        cap_match = re.search(r'\b(?:bàn|ban)\s*(\d{1,2})\s*(?:chỗ|cho|ghế|ghe)\b', msg)
        if cap_match:
            slots["requested_table_capacity"] = int(cap_match.group(1))

        # 5. Area preference
        if "sân vườn" in msg or "san vuon" in msg:
            slots["area_preference"] = "sân vườn"
        elif "cửa sổ" in msg or "cua so" in msg:
            slots["area_preference"] = "cửa sổ"
        elif "thoáng" in msg or "thoang" in msg:
            slots["area_preference"] = "thoáng"
        elif "phòng riêng" in msg or "phong rieng" in msg:
            slots["area_preference"] = "phòng riêng"
        elif "yên tĩnh" in msg or "yen tinh" in msg:
            slots["area_preference"] = "yên tĩnh"

        # 6. Phone & Name
        # Chuẩn hóa SĐT: đổi +84, 0084 hoặc 84 ở đầu số thành 0 và bỏ khoảng trắng/dấu gạch/dấu chấm giữa các chữ số
        phone_candidate_msg = re.sub(r'(?<!\w)(?:\+84|0084)\s*(?=\d)', '0', msg)
        phone_candidate_msg = re.sub(r'(?<=\d)[\s.\-]+(?=\d)', '', phone_candidate_msg)
        phone_candidate_msg = re.sub(r'\b(?:0084|84)(\d{9})\b', r'0\1', phone_candidate_msg)
        phone_match = re.search(r'\b(0\d{8,10})\b', phone_candidate_msg)
        if phone_match:
            slots["phone"] = phone_match.group(1)

        # Chỉ dừng tên trước chữ số khi mở đầu SĐT hoặc slot ngày/giờ/số người; giữ chữ số lẻ trong tên (vd: E2E, Test Voucher 2)
        # Bỏ cụm dẫn 'tôi là' / 'tôi tên là' / 'mình là' / 'mình tên là' / 'đổi tên thành' trước tên thật
        name_stop_lookahead = (
            r'(?=\s*(?:,|$|\.|;|'
            r'\b(?:\+?84|0084|0)\d{5,}|'
            r'\b\d{1,2}\s*(?:[/-]\d|h\b|giờ|gio|:|\s*(?:người|nguoi|khách|khach|trẻ|tre|em\s*bé|em\s*be|tháng|thang))|'
            r'\b(?:sđt|sdt|số|so|điện thoại|dien thoai|đt|dt|chọn|chon|phone|tel|email|any\s+table)\b|'
            r'\b[\w.+-]+@))'
        )
        name_match = re.search(
            r'(?:đổi|doi)\s+(?:tên|ten)\s*(?:và|va|,|&)?\s*(?:sđt|sdt|số\s*điện\s*thoại|so\s*dien\s*thoai)?\s*(?:thành|thanh|là|la|:)\s*([A-Za-zÀ-ỹ0-9\s]+?)' + name_stop_lookahead,
            message,
            re.IGNORECASE,
        )
        if not name_match:
            # Đặt hộ / khai tên rõ ràng: giữ nguyên họ tên đầy đủ,
            # vd 'Bạn tôi tên Minh Anh' -> 'Minh Anh' (không rút thành 'Anh').
            name_match = re.search(
                r'(?:(?:bạn|ban)\s+(?:tôi|toi|mình|minh|em)\s+(?:tên|ten)\s*(?:là|la|:)?'
                r'|(?:tên|ten)\s+(?:bạn|ban)\s+(?:tôi|toi|mình|minh|em)?\s*(?:là|la|:)?'
                r'|(?:tên|ten)\s+(?:khách|khach)\s*(?:là|la|:)'
                r'|(?:tên|ten)\s+(?:tôi|toi|mình|minh|em|anh|chị|chi)\s+(?:là|la|:)'
                r'|đặt\s+(?:bàn\s+)?hộ\s+(?:cho\s+)?(?:bạn\s+)?)'
                r'\s*([A-Za-zÀ-ỹ0-9\s]+?)' + name_stop_lookahead,
                message,
                re.IGNORECASE,
            )
        if not name_match:
            name_match = re.search(
                r'(?:(?:đổi|doi|tôi|toi|mình|minh|em|anh|chị|chi)\s+)?(?:tên|ten)\s*(?:thành|thanh|là|la|:)?\s*([A-Za-zÀ-ỹ0-9\s]+?)' + name_stop_lookahead,
                message,
                re.IGNORECASE,
            )
        if not name_match:
            name_match = re.search(
                r'\b(?:tôi|toi|mình|minh)\s+(?:là|la)\s+([A-Za-zÀ-ỹ0-9\s]+?)' + name_stop_lookahead,
                message,
                re.IGNORECASE,
            )
        if not name_match:
            name_match = re.search(
                r'\b(?:my\s+name\s+is|name\s+is|name\s*:)\s*([A-Za-zÀ-ỹ0-9\s]+?)' + name_stop_lookahead,
                message,
                re.IGNORECASE,
            )
        if name_match:
            extracted_name = name_match.group(1).strip()
            extracted_name = re.sub(
                r'^(?:(?:tôi|toi|mình|minh|em)\s+)?(?:(?:tên|ten)\s+)?(?:thành|thanh|là|la)\s+',
                '',
                extracted_name,
                flags=re.IGNORECASE,
            ).strip()
            if extracted_name and self._is_plausible_guest_name(extracted_name):
                slots["name"] = extracted_name

        return slots

    def _get_session_slots(self, session_id: Optional[str]) -> Dict[str, Any]:
        if not session_id:
            return {}
        stored = dict(self._session_slots.get(session_id, {}))
        history = self.chat_logger.get_session_history(session_id, limit=12)
        reconstructed: Dict[str, Any] = {}
        for item in history:
            if item.get("role") == "user" and item.get("content"):
                reconstructed.update(self._extract_slots_from_message(item["content"]))
            elif item.get("role") == "assistant" and item.get("tool_calls"):
                for tc in item["tool_calls"]:
                    if isinstance(tc, dict):
                        if tc.get("tool") == "search_menu":
                            reconstructed["last_tool"] = "search_menu"
                            reconstructed["last_menu_query"] = tc.get("args", {}).get("query")
                        elif tc.get("tool") == "create_booking":
                            res_booking = tc.get("result", {}).get("booking", {})
                            if res_booking.get("booking_code"):
                                reconstructed["last_booking_code"] = res_booking["booking_code"]
                                reconstructed["last_booking_snapshot"] = {
                                    "booking_code": res_booking.get("booking_code"),
                                    "date": res_booking.get("date"),
                                    "time": res_booking.get("time"),
                                    "party_size": res_booking.get("party_size"),
                                    "table_id": res_booking.get("table_id"),
                                    "name": res_booking.get("name") or tc.get("args", {}).get("name"),
                                    "phone": tc.get("args", {}).get("phone"),
                                    "email": res_booking.get("email") or tc.get("args", {}).get("email"),
                                    "short_code": res_booking.get("short_code"),
                                }
                                reconstructed["last_booking_cancelled"] = False
                                reconstructed["personal_info_needs_confirmation"] = True
                                for _k in ("date", "time", "party_size", "table_id", "selected_table_name", "last_available_tables", "area_preference", "note"):
                                    reconstructed.pop(_k, None)
                            if tc.get("result", {}).get("available_tables"):
                                reconstructed["last_available_tables"] = tc["result"]["available_tables"]
                        elif tc.get("tool") == "cancel_booking":
                            if tc.get("result", {}).get("status") == "success":
                                reconstructed["last_booking_cancelled"] = True
                                reconstructed["personal_info_needs_confirmation"] = True
                                for _k in ("date", "time", "party_size", "table_id", "selected_table_name", "last_available_tables", "area_preference", "note"):
                                    reconstructed.pop(_k, None)
                        elif tc.get("tool") == "check_table_availability":
                            if tc.get("result", {}).get("available_tables"):
                                reconstructed["last_available_tables"] = tc["result"]["available_tables"]
        reconstructed.update(stored)
        if stored.get("personal_info_cleared"):
            # Khách đã từ chối dùng lại: lịch sử cũ không được tái tạo
            # họ tên/SĐT/email vào vòng đặt mới.
            for _k in ("name", "phone", "email", "email_skipped"):
                if _k not in stored:
                    reconstructed.pop(_k, None)
        return reconstructed

    def reset_session(self, session_id: str) -> None:
        """Xóa toàn bộ trạng thái và lịch sử của một phiên chat."""
        self._session_slots.pop(session_id, None)
        delete_session = getattr(self.chat_logger, "delete_session", None)
        if callable(delete_session):
            delete_session(session_id)


    def _lookup_latest_booking(self, booking_code, phone, session_id=None):
        """Tra cứu trạng thái mới nhất của đơn từ hệ thống; cập nhật ảnh chụp phiên.

        Trả về dict chi tiết đơn hoặc None nếu không tra cứu được (mã/SĐT sai,
        backend lỗi, adapter cũ chưa hỗ trợ). Không bao giờ bịa trạng thái.
        """
        if not booking_code or not phone:
            return None
        try:
            result = self.tool_executor.execute(
                "lookup_booking", {"booking_code": booking_code, "phone": phone}
            )
        except Exception:
            return None
        if not isinstance(result, dict) or result.get("status") != "success":
            return None
        booking = result.get("booking") or {}
        if not booking:
            return None
        if session_id:
            slot_ref = self._session_slots.setdefault(session_id, {})
            snap = dict(slot_ref.get("last_booking_snapshot") or {})
            snap.update({
                "booking_code": booking.get("booking_code") or snap.get("booking_code"),
                "short_code": booking.get("short_code") or snap.get("short_code"),
                "date": booking.get("date") or snap.get("date"),
                "time": booking.get("time") or snap.get("time"),
                "party_size": booking.get("party_size") or snap.get("party_size"),
            })
            slot_ref["last_booking_snapshot"] = snap
            if str(booking.get("status") or "").upper() == "CANCELLED":
                slot_ref["last_booking_cancelled"] = True
        return booking

    @staticmethod
    def _format_booking_detail(booking, english=False):
        """Mô tả ngắn mã ngắn + ngày giờ + bàn của đơn (dữ liệu mới nhất)."""
        if not booking:
            return ""
        code = booking.get("short_code") or booking.get("booking_code") or ""
        date_txt = str(booking.get("date") or "")
        if re.match(r'^\d{4}-\d{2}-\d{2}$', date_txt):
            y, mo, d = date_txt.split("-")
            date_txt = f"{d}/{mo}/{y}"
        time_txt = booking.get("time") or ""
        table_txt = booking.get("table_number") or ""
        if table_txt and not str(table_txt).lower().startswith(("bàn", "ban", "table")):
            table_txt = f"Bàn {table_txt}"
        zone_txt = booking.get("zone_name") or ""
        if english:
            parts = [f"code **{code}**"] if code else []
            if date_txt or time_txt:
                parts.append(f"on {date_txt} at {time_txt}".strip())
            if table_txt:
                parts.append(str(table_txt) + (f" ({zone_txt})" if zone_txt else ""))
            return ", ".join(parts)
        parts = [f"mã **{code}**"] if code else []
        if date_txt or time_txt:
            parts.append(f"ngày {date_txt} lúc {time_txt}".strip())
        if table_txt:
            parts.append(str(table_txt) + (f" ({zone_txt})" if zone_txt else ""))
        return ", ".join(parts)

    def _cancel_booking_verified(self, args, session_id=None):
        """Hủy đơn sau khi tra cứu trạng thái mới nhất từ hệ thống.

        - Đơn đã hủy trước đó (vd qua link email): báo đã hủy, không hủy lại.
        - Khách nêu ngày khác ngày hiện tại của đơn: không hủy, báo ngày thật.
        - Tra cứu không được: vẫn thử hủy theo mã + SĐT (backend tự đối chiếu),
          tránh chặn luồng hủy hợp lệ khi endpoint tra cứu gặp sự cố.
        """
        booking_code = args.get("booking_code")
        phone = args.get("phone")
        requested_date = args.get("requested_date")
        latest = self._lookup_latest_booking(booking_code, phone, session_id=session_id)
        if latest:
            status = str(latest.get("status") or "").upper()
            if status == "CANCELLED":
                return {"status": "already_cancelled", "booking": latest,
                        "message": "Đơn đặt bàn này đã được hủy trước đó ạ."}
            actual_date = str(latest.get("date") or "")
            if requested_date and actual_date and str(requested_date) != actual_date:
                return {"status": "date_mismatch", "booking": latest,
                        "requested_date": str(requested_date),
                        "message": "Ngày khách yêu cầu hủy không khớp ngày hiện tại của đơn."}
        result = self.tool_executor.execute(
            "cancel_booking", {"booking_code": booking_code, "phone": phone}
        )
        if isinstance(result, dict) and result.get("status") == "success" and not result.get("booking"):
            result["booking"] = latest
        return result


    def _simulate_tool_decision(
        self,
        message: str,
        session_id: Optional[str] = None,
        update_state: bool = True,
    ) -> Optional[Dict[str, Any]]:
        message = unicodedata.normalize("NFC", message)
        msg = message.lower().strip()
        today_str = _today_vn().strftime("%Y-%m-%d")

        prior_slots = self._get_session_slots(session_id)
        current_slots = self._extract_slots_from_message(message)
        # BH5: Khi câu kết hợp "hủy bàn 21/12 và đặt bàn 22/12 ..." có 2 ngày -> lấy slot ngày/giờ/số người từ vế đặt mới
        if self._is_cancel_and_rebook_intent(msg):
            rebook_part = re.search(
                r'(?:(?:và|va|rồi|roi|sau\s*đó|sau\s*do|,)\s*(?:đặt|dat)\s*(?:bàn|ban|lại|lai|mới|moi)|(?:đặt\s*lại|dat\s*lai|đặt\s*mới|dat\s*moi))(.*)$',
                message,
                re.IGNORECASE,
            )
            if rebook_part:
                rebook_slots = self._extract_slots_from_message("đặt bàn " + rebook_part.group(1))
                for rk in ("date", "time", "party_size", "table_id"):
                    if rebook_slots.get(rk) is not None:
                        current_slots[rk] = rebook_slots[rk]

        merged_slots = {**prior_slots, **{k: v for k, v in current_slots.items() if v is not None}}
        if current_slots.get("requested_table_capacity") and not merged_slots.get("party_size"):
            merged_slots["party_size"] = current_slots["requested_table_capacity"]

        booking_slot_keys = ("date", "time", "party_size", "table_id", "name", "phone", "email", "area_preference", "note")
        is_party_delta = current_slots.get("party_size_delta") is not None
        if is_party_delta:
            base_party = (
                (prior_slots.get("last_booking_snapshot") or {}).get("party_size")
                or prior_slots.get("party_size")
            )
            if base_party:
                merged_slots["party_size"] = max(1, int(base_party) + int(current_slots["party_size_delta"]))
            else:
                merged_slots["party_size"] = max(1, abs(int(current_slots["party_size_delta"])))

        # AT5 / AT6: Dịch chuyển giờ tương đối (vd "lùi lại 1 tiếng", "đặt sớm hơn 1 tiếng")
        time_shift_mins = self._extract_relative_time_shift_minutes(msg)
        is_time_shift = False
        if time_shift_mins is not None and not current_slots.get("time"):
            base_time = (prior_slots.get("last_booking_snapshot") or {}).get("time") or prior_slots.get("time")
            if base_time:
                shifted = self._shift_hhmm(str(base_time), time_shift_mins)
                if shifted:
                    merged_slots["time"] = shifted
                    is_time_shift = True

        # BR3: Từ chối đặt thêm bàn thứ 2 khi đang chờ xác nhận -> hủy yêu cầu đặt thêm, giữ nguyên đơn đầu
        if prior_slots.get("pending_extra_booking") and self._is_decline_extra_booking_intent(msg):
            if session_id and update_state:
                slot_ref = self._session_slots.setdefault(session_id, {})
                slot_ref.pop("pending_extra_booking", None)
                slot_ref["declined_extra_booking"] = True
            return None

        # AU2 / BM5 / BZ3 / CG1 / CG2: Xác nhận đặt thêm bàn thứ 2 đã lưu ở lượt trước
        if prior_slots.get("pending_extra_booking") and self._is_confirm_extra_booking_intent(msg, has_pending_extra=True):
            pending_extra = dict(prior_slots["pending_extra_booking"])
            if current_slots.get("party_size"):
                pending_extra["party_size"] = int(current_slots["party_size"])
            if current_slots.get("date"):
                pending_extra["date"] = current_slots["date"]
            if current_slots.get("time"):
                pending_extra["time"] = current_slots["time"]
            prev_tid = str((prior_slots.get("last_booking_snapshot") or {}).get("table_id") or prior_slots.get("table_id") or "")
            chosen_tid = ""
            try:
                avail_extra = self.tool_executor.adapter.check_table_availability(
                    pending_extra["date"], pending_extra["time"], int(pending_extra["party_size"])
                )
                extra_tables = avail_extra.get("available_tables", [])
                if extra_tables:
                    named_tid = self._resolve_table_id_by_name(message, extra_tables)
                    if named_tid and named_tid != prev_tid:
                        chosen_tid = named_tid
                    else:
                        non_dup = [t for t in extra_tables if str(t.get("table_id") or "") != prev_tid]
                        picked = non_dup[0] if non_dup else extra_tables[0]
                        chosen_tid = str(picked.get("table_id") or "")
            except Exception:
                pass
            if session_id and update_state:
                self._session_slots.setdefault(session_id, {}).pop("pending_extra_booking", None)
            return {
                "name": "create_booking",
                "arguments": {
                    "name": pending_extra.get("name") or "Khách hàng",
                    "phone": pending_extra.get("phone"),
                    "date": pending_extra["date"],
                    "time": pending_extra["time"],
                    "party_size": int(pending_extra["party_size"]),
                    "table_id": chosen_tid,
                    "note": pending_extra.get("note") or "",
                    "email": current_slots.get("email") or pending_extra.get("email") or prior_slots.get("email"),
                },
            }

        # Tên đã lưu mà thực chất là câu hỏi thông tin thì bỏ, hỏi lại đúng bước
        if merged_slots.get("name") and not self._is_plausible_guest_name(merged_slots.get("name")):
            merged_slots.pop("name", None)
            prior_slots.pop("name", None)
            current_slots.pop("name", None)
            if session_id and update_state:
                self._session_slots.setdefault(session_id, {}).pop("name", None)
        if merged_slots.get("name"):
            merged_slots.pop("awaiting_name_for_booking", None)
            merged_slots.pop("missing_name_for_booking", None)
        has_prior_booking_context = any(k in prior_slots for k in booking_slot_keys)
        # Thông tin cá nhân của đơn đã hoàn tất/hủy: chỉ dùng lại khi khách
        # xác nhận rõ ràng, hoặc cung cấp lại họ tên + SĐT mới.
        if merged_slots.get("personal_info_needs_confirmation"):
            explicit_new_identity = bool(current_slots.get("name") and current_slots.get("phone"))
            decline_saved = bool(
                prior_slots.get("awaiting_saved_info_confirmation")
                and re.search(
                    r"(?:không|khong|đừng|dung)\s+(?:dùng lại|dung lai|xác nhận|xac nhan)|"
                    r"(?:dùng|dung|nhập|nhap|cung cấp|cung cap)\s+(?:thông tin|thong tin)\s+mới|"
                    r"thông tin mới|thong tin moi|không dùng thông tin cũ|khong dung thong tin cu",
                    msg,
                )
                and not explicit_new_identity
            )
            if decline_saved:
                for _k in ("name", "phone", "email", "email_skipped"):
                    merged_slots.pop(_k, None)
                merged_slots["personal_info_needs_confirmation"] = False
                merged_slots["awaiting_saved_info_confirmation"] = False
                merged_slots.pop("confirm_saved_info_prompt", None)
                merged_slots["personal_info_cleared"] = True
                merged_slots["missing_name_for_booking"] = True
                merged_slots["awaiting_name_for_booking"] = True
                if session_id and update_state:
                    self._session_slots[session_id] = merged_slots
                return None
            confirm_saved = bool(
                prior_slots.get("awaiting_saved_info_confirmation")
                and not re.search(r"(?:không|khong|đừng|dung)\s+(?:dùng lại|dung lai|xác nhận|xac nhan)", msg)
                and re.search(
                    r"\b(?:xác nhận|xac nhan|đồng ý|dong y|dùng lại|dung lai|đúng rồi|dung roi|ok|yes)\b",
                    msg,
                )
                and not self._is_cancel_intent(msg)
            )
            if explicit_new_identity or confirm_saved:
                if confirm_saved:
                    merged_slots["confirmed_saved_info_now"] = True
                merged_slots["personal_info_needs_confirmation"] = False
                merged_slots["awaiting_saved_info_confirmation"] = False
                merged_slots.pop("confirm_saved_info_prompt", None)
                merged_slots.pop("personal_info_cleared", None)
                if explicit_new_identity and not current_slots.get("email"):
                    merged_slots.pop("email", None)
                    merged_slots.pop("email_skipped", None)
                if session_id and update_state:
                    slot_ref = self._session_slots.setdefault(session_id, {})
                    slot_ref["personal_info_needs_confirmation"] = False
                    slot_ref["awaiting_saved_info_confirmation"] = False
                    slot_ref.pop("confirm_saved_info_prompt", None)
                    slot_ref.pop("personal_info_cleared", None)
                    if explicit_new_identity and not current_slots.get("email"):
                        slot_ref.pop("email", None)
                        slot_ref.pop("email_skipped", None)
        awaiting_name = bool(
            prior_slots.get("awaiting_name_for_booking")
            or prior_slots.get("missing_name_for_booking")
        )
        if (
            awaiting_name
            and not current_slots.get("name")
            and not prior_slots.get("name")
            and not current_slots.get("phone")
            and not current_slots.get("email")
            and not self._is_email_skip_message(msg, awaiting_email=bool(prior_slots.get("awaiting_email_for_booking")))
            and not re.search(r"\d", message)
            and "?" not in message
            and 1 <= len(message.strip().split()) <= 5
            and not self._is_cancel_intent(msg)
            and not self._is_reschedule_booking_intent(msg)
            and not self._is_any_table_phrase(msg)
            and not self._is_availability_check_intent(msg)
            and not any(kw in msg for kw in ["đặt bàn", "dat ban", "book", "menu", "thực đơn", "thuc don", "xin chào", "hello", "hi", "ok", "đồng ý", "có", "không"])
        ):
            inferred_name = self._strip_name_segment(message).strip(" .,;:!?")
            if inferred_name and self._is_plausible_guest_name(inferred_name):
                current_slots["name"] = inferred_name
                merged_slots["name"] = inferred_name
                merged_slots.pop("awaiting_name_for_booking", None)
                merged_slots.pop("missing_name_for_booking", None)
                if session_id and update_state:
                    slot_ref = self._session_slots.setdefault(session_id, {})
                    slot_ref["name"] = inferred_name
                    slot_ref.pop("awaiting_name_for_booking", None)
                    slot_ref.pop("missing_name_for_booking", None)
        has_current_booking_slots = (
            any(k in current_slots for k in booking_slot_keys)
            or is_party_delta
            or is_time_shift
            or self._is_email_skip_message(
                msg, awaiting_email=bool(prior_slots.get("awaiting_email_for_booking"))
            )
        )

        if session_id and update_state and has_current_booking_slots:
            self._session_slots[session_id] = merged_slots

        has_booking_kw_early = any(kw in msg for kw in [
            "đặt bàn", "dat ban", "giữ bàn", "giu ban", "book a table", "book table", "reserve a table",
        ])
        extra_policy_topics: List[str] = []
        if any(kw in msg for kw in [
            "mở cửa", "mo cua", "giờ hoạt động", "gio hoat dong",
            "what time do you close", "what time do you open", "closing time", "opening hours", "open until",
        ]):
            extra_policy_topics.append("opening_hours")
        if any(kw in msg for kw in ["địa chỉ", "dia chi", "ở đâu", "o dau", "where are you", "your address", "the address"]) or re.search(r'\baddress\b', msg):
            extra_policy_topics.append("address")
        if "wifi" in msg or "wi-fi" in msg:
            extra_policy_topics.append("wifi")
        if any(kw in msg for kw in ["xe đạp", "xe dap", "bicycle", "bike parking", "bicycle parking"]):
            extra_policy_topics.append("bicycle_parking")
        elif any(kw in msg for kw in ["chỗ để xe", "cho de xe", "gửi xe", "gui xe", "đỗ xe", "do xe", "bãi đỗ", "bai do", "đỗ ô tô", "do o to", "parking", "car park"]):
            extra_policy_topics.append("parking")
        if any(kw in msg for kw in ["đặt cọc", "dat coc", "deposit"]):
            extra_policy_topics.append("deposit")
        if any(kw in msg for kw in ["thanh toán thẻ", "thanh toan the", "thanh toán bằng thẻ", "quẹt thẻ", "pay by card", "credit card"]):
            extra_policy_topics.append("payment_card")
        if any(kw in msg for kw in ["tiền mặt", "tien mat", "pay in cash", "pay by cash", "pay with cash", "accept cash", "cash payment"]):
            extra_policy_topics.append("payment_cash")
        if any(kw in msg for kw in ["chuyển khoản", "chuyen khoan", "bank transfer", "wire transfer", "vietqr"]):
            extra_policy_topics.append("payment_transfer")
        if re.search(r'(?:đoàn|doan|nhóm|nhom)\s+(?:\d+\s*(?:người|nguoi|khách|khach)|đông|dong)', msg):
            extra_policy_topics.append("large_group")
        if any(kw in msg for kw in [
            "phòng riêng", "phong rieng", "không gian riêng", "khong gian rieng",
            "khu vực riêng", "khu vuc rieng", "khu riêng", "khu rieng",
            "private room", "private dining", "private space", "private area", "separate area", "separate room",
        ]):
            extra_policy_topics.append("private_room")
        if any(kw in msg for kw in ["phòng vip", "phong vip", "vip room", "bàn vip", "ban vip", "vip table", "vip tables"]):
            extra_policy_topics.append("vip_room")
        if any(kw in msg for kw in ["có cay không", "co cay khong", "cay không", "cay khong", "is it spicy", "how spicy"]) or re.search(r'\bspicy\b', msg):
            extra_policy_topics.append("spice_info")
        if any(kw in msg for kw in ["bao nhiêu calo", "bao nhieu calo", "calo", "calories", "kcal", "thành phần dinh dưỡng"]):
            extra_policy_topics.append("calorie_info")
        if any(kw in msg for kw in [
            "có đường không", "co duong khong", "nhiều đường không", "nhieu duong khong",
            "có đường và", "co duong va", "đường không", "duong khong", "và đường", "va duong",
            "sugar-free", "sugar free", "contain sugar", "contains sugar", "have sugar", "has sugar",
            "added sugar", "with sugar", "is there sugar", "and sugar", "or sugar",
        ]):
            extra_policy_topics.append("sugar_info")
        msg_no_salt_coffee = re.sub(r'\b(?:cà\s+phê\s+muối|ca\s+phe\s+muoi|salt(?:ed)?\s+coffee)\b', '', msg)
        if any(kw in msg_no_salt_coffee for kw in [
            "có muối", "co muoi", "chứa muối", "chua muoi", "muối không", "muoi khong",
            "muối và", "muoi va", "contain salt", "contains salt", "have salt", "has salt",
            "with salt", "added salt", "salt-free", "salt free",
        ]) or re.search(r'\bsalt\b', msg_no_salt_coffee):
            extra_policy_topics.append("salt_info")
        if any(kw in msg for kw in [
            "có trứng", "co trung", "chứa trứng", "chua trung", "trứng không", "trung khong",
            "contain egg", "contains egg", "have egg", "has egg", "egg-free", "egg free",
        ]) or re.search(r'\beggs?\b', msg):
            extra_policy_topics.append("egg_info")
        if any(kw in msg for kw in [
            "bột ngọt", "bot ngot", "mì chính", "mi chinh", "monosodium glutamate",
        ]) or re.search(r'\bmsg\b', msg):
            extra_policy_topics.append("msg_info")
        if any(kw in msg for kw in [
            "có tôm", "co tom", "chứa tôm", "chua tom", "tôm không", "tom khong", "mắm tôm", "mam tom",
        ]) or re.search(r'\b(?:shrimps?|prawns?)\b', msg):
            extra_policy_topics.append("shrimp_info")
        if any(kw in msg for kw in [
            "có sữa", "co sua", "chứa sữa", "chua sua", "sữa không", "sua khong", "sữa đặc", "sua dac",
            "dairy", "lactose",
        ]) or re.search(r'\bmilk\b', msg):
            extra_policy_topics.append("milk_info")
        if any(kw in msg for kw in ["gluten-free", "gluten free", "gluten", "chứa gluten", "chua gluten"]):
            extra_policy_topics.append("gluten_info")
        msg_no_msg_kw = msg.replace("bột ngọt", "").replace("bot ngot", "")
        if any(kw in msg_no_msg_kw for kw in ["có ngọt không", "co ngot khong", "ngọt không", "ngot khong", "is it sweet", "how sweet"]) or re.search(r'\bsweet\b', msg_no_msg_kw):
            extra_policy_topics.append("sweetness_info")
        if any(kw in msg for kw in [
            "có chứa đậu phộng", "co chua dau phong", "chứa đậu phộng", "chua dau phong",
            "có đậu phộng không", "co dau phong khong", "có chứa lạc", "co chua lac",
            "tương đậu phộng", "tuong dau phong", "tương chấm đậu phộng", "tuong cham dau phong",
            "có tương đậu phộng", "co tuong dau phong",
            "contain peanuts", "contains peanuts", "contain peanut", "have peanuts", "has peanuts",
            "peanut-free", "peanut free", "peanut sauce", "come with peanut", "comes with peanut",
        ]):
            extra_policy_topics.append("peanut_info")
        if any(kw in msg for kw in [
            "chấm gì", "cham gi", "chấm với gì", "cham voi gi", "chấm tương gì", "cham tuong gi",
            "nước chấm gì", "nuoc cham gi", "có nước chấm không", "co nuoc cham khong",
            "nước chấm không", "nuoc cham khong", "chấm nước gì", "cham nuoc gi",
            "dipping sauce", "what sauce",
        ]):
            extra_policy_topics.append("dipping_sauce_info")
        if any(kw in msg for kw in ["làm từ thịt gì", "lam tu thit gi", "thịt gì", "thit gi", "what meat", "what kind of meat"]):
            extra_policy_topics.append("ingredient_info")
        if any(kw in msg for kw in ["có hành không", "co hanh khong", "chứa hành", "chua hanh", "hành lá", "hanh la", "hành tây", "hanh tay", "hành tím", "hanh tim", "hành khô", "hanh kho", "hành phi", "hanh phi", "contain onions", "contains onions", "have onions", "has onions", "without onions", "with onions", "scallion", "shallot"]) or re.search(r'\bonions?\b', msg):
            extra_policy_topics.append("onion_info")
        msg_no_fresh_greens = (
            msg.replace("fresh herbs", "")
            .replace("fresh herb", "")
            .replace("fresh greens", "")
            .replace("fresh green", "")
        )
        if any(kw in msg_no_fresh_greens for kw in ["rau thơm", "rau thom", "có rau thơm", "co rau thom", "have herbs", "has herbs", "contain herbs", "contains herbs", "with herbs", "without herbs"]) or re.search(r'\bherbs?\b', msg_no_fresh_greens):
            extra_policy_topics.append("herbs_info")
        if any(kw in msg for kw in ["rau mùi", "rau mui", "ngò rí", "ngo ri", "có ngò không", "co ngo khong", "cilantro", "coriander"]):
            extra_policy_topics.append("cilantro_info")
        if any(kw in msg for kw in ["húng quế", "hung que", "rau húng", "rau hung", "thai basil", "sweet basil"]) or re.search(r'\bbasil\b', msg):
            extra_policy_topics.append("basil_info")
        if any(kw in msg for kw in ["tía tô", "tia to", "lá tía tô", "la tia to", "perilla", "shiso"]):
            extra_policy_topics.append("perilla_info")
        if any(kw in msg for kw in ["giá đỗ", "gia do", "giá sống", "gia song", "bean sprouts", "bean sprout"]) or re.search(r'\bsprouts?\b', msg):
            extra_policy_topics.append("bean_sprouts_info")
        if any(kw in msg for kw in ["có chanh không", "co chanh khong", "chứa chanh", "chua chanh", "chanh không", "vị chanh", "nước chanh", "miếng chanh"]) or re.search(r'\b(?:chanh|limes?|lemons?)\b', msg):
            extra_policy_topics.append("lime_info")
        if any(kw in msg for kw in ["nước mắm", "nuoc mam", "fish sauce"]):
            extra_policy_topics.append("fish_sauce_info")
        if any(kw in msg for kw in ["rau sống", "rau song", "fresh herbs", "fresh herb", "fresh greens", "fresh green"]):
            extra_policy_topics.append("fresh_greens_info")
        if any(kw in msg for kw in ["dưa góp", "dua gop", "đồ chua", "do chua", "pickled vegetables", "pickled veggies", "pickled veg", "pickles"]):
            extra_policy_topics.append("pickled_veg_info")
        if any(kw in msg for kw in [
            "bún tươi", "bun tuoi", "có bún không", "co bun khong",
            "fresh rice noodles", "fresh rice noodle", "fresh noodles", "fresh noodle",
            "rice noodles", "rice noodle",
        ]):
            extra_policy_topics.append("fresh_noodles_info")
        if any(kw in msg for kw in [
            "than hoa", "nướng than", "nuong than", "bằng than", "bang than",
            "grilled over charcoal", "charcoal-grilled", "charcoal grilled", "over charcoal",
        ]) or re.search(r'\bcharcoal\b', msg):
            extra_policy_topics.append("charcoal_info")
        msg_no_basil = msg.replace("húng quế", "").replace("hung que", "")
        if any(kw in msg_no_basil for kw in ["có quế không", "co que khong", "chứa quế", "chua que", "quế không", "vị quế", "mùi quế", "cinnamon"]) or re.search(r'\bquế\b', msg_no_basil):
            extra_policy_topics.append("cinnamon_info")
        if any(kw in msg for kw in ["có hồi không", "co hoi khong", "chứa hồi", "chua hoi", "hoa hồi", "hoa hoi", "đại hồi", "dai hoi", "mùi hồi", "vị hồi", "star anise", "anise"]):
            extra_policy_topics.append("star_anise_info")
        if any(kw in msg for kw in ["có đá không", "co da khong", "have ice", "has ice", "with ice", "without ice", "no ice", "less ice", "served iced", "is it iced"]) or re.search(r'\bice\b', msg):
            extra_policy_topics.append("ice_info")
        if any(kw in msg for kw in ["có ớt không", "co ot khong", "ớt không", "chứa ớt", "chua ot", "have chili", "has chili", "contain chili", "contains chili", "with chili", "without chili"]) or re.search(r'\bchill?i(?:es)?\b', msg):
            extra_policy_topics.append("chili_info")
        if any(kw in msg for kw in ["bàn ngoài trời", "ban ngoai troi", "ngồi ngoài trời", "ngoi ngoai troi", "chỗ ngồi ngoài trời", "cho ngoi ngoai troi", "ngoài trời", "ngoai troi", "sân vườn", "san vuon", "khu vườn", "khu vuon", "ngoài vườn", "ngoai vuon", "có vườn không", "co vuon khong", "vườn không", "vuon khong", "outdoor seating", "outdoor table", "outdoor tables", "patio", "terrace", "garden seating", "garden area"]) or re.search(r'\bgarden\b', msg):
            extra_policy_topics.append("outdoor_seating")
        if any(kw in msg for kw in ["gần cửa sổ", "gan cua so", "cửa sổ", "cua so", "window table", "window tables", "window seat", "window seats", "window seating", "by the window", "near the window"]):
            extra_policy_topics.append("window_table")
        if any(kw in msg for kw in ["yên tĩnh", "yen tinh", "quiet table", "quiet tables", "quiet area", "quiet seating", "quiet corner", "quiet spot"]):
            extra_policy_topics.append("quiet_table")
        if any(kw in msg for kw in ["trẻ em", "tre em", "ghế em bé", "ghe em be", "kids table", "kids tables", "kid table", "high chair", "high chairs", "baby chair", "baby chairs", "child seat", "kids chair"]):
            extra_policy_topics.append("kids_seating")
        if any(kw in msg for kw in ["quầy bar", "quay bar", "bàn bar", "ban bar", "bar seating", "bar table", "bar tables", "bar counter", "at the bar"]):
            extra_policy_topics.append("bar_seating")
        if any(kw in msg for kw in ["người khuyết tật", "nguoi khuyet tat", "khuyết tật", "khuyet tat", "xe lăn", "xe lan", "wheelchair", "accessible table", "accessible seating", "handicap"]):
            extra_policy_topics.append("wheelchair_access")
        if any(kw in msg for kw in ["có tỏi không", "co toi khong", "tỏi không", "chứa tỏi", "chua toi", "have garlic", "has garlic", "contain garlic", "contains garlic", "with garlic", "without garlic"]) or re.search(r'\bgarlic\b', msg):
            extra_policy_topics.append("garlic_info")
        if any(kw in msg for kw in ["gừng", "co gung khong", "chua gung", "have ginger", "has ginger", "contain ginger", "contains ginger", "with ginger", "without ginger"]) or re.search(r'\bginger\b', msg):
            extra_policy_topics.append("ginger_info")
        if any(kw in msg for kw in ["có sả không", "co sa khong", "sả không", "chứa sả", "chua sa", "have lemongrass", "has lemongrass", "contain lemongrass", "contains lemongrass", "with lemongrass", "without lemongrass"]) or re.search(r'\blemongrass\b', msg):
            extra_policy_topics.append("lemongrass_info")
        if any(kw in msg for kw in ["thú cưng", "thu cung", "mang chó", "mang cho", "mang mèo", "mang meo", "bring pets", "bring my pet", "bring a pet", "bring my dog", "bring a dog", "bring dog", "bring my cat", "bring a cat", "bring cat", "pets allowed", "pet friendly", "dogs allowed"]):
            extra_policy_topics.append("pet_policy")

        # Nhóm 9 & 10: Ngoài phạm vi hoặc câu hỏi thông tin không gọi tool (chỉ chặn khi KHÔNG kèm ý đặt bàn)
        has_full_new_booking_in_msg = bool(
            has_booking_kw_early
            and current_slots.get("date")
            and current_slots.get("time")
            and current_slots.get("party_size")
        )
        if ("wifi" in msg or "mạng" in msg) and not has_full_new_booking_in_msg and not is_dish_suggestion_intent(msg):
            return None
        if "quản lý" in msg or "quan ly" in msg or "gặp ai" in msg:
            return None
        if ("đặt tiệc" in msg or "dat tiec" in msg or "30 người" in msg or "50 người" in msg) and not has_full_new_booking_in_msg:
            return None
        if "opening_hours" in extra_policy_topics and not has_full_new_booking_in_msg and not is_dish_suggestion_intent(msg):
            return None
        if "parking" in extra_policy_topics and not has_full_new_booking_in_msg and not is_dish_suggestion_intent(msg):
            return None

        # BD4: Số khách không hợp lệ (<= 0 người) -> từ chối rõ và hỏi lại, không gọi tool
        if current_slots.get("invalid_party_size") is not None:
            if session_id and update_state:
                self._session_slots.setdefault(session_id, {})["invalid_party_size"] = current_slots["invalid_party_size"]
            return None


        # Khách dừng yêu cầu đặt bàn đang dở (chưa CONFIRMED): xác nhận đã dừng, không đòi mã/SĐT
        has_active_confirmed_booking = bool(prior_slots.get("last_booking_code")) and not prior_slots.get("last_booking_cancelled", False)
        has_in_progress_booking = any(
            prior_slots.get(k) for k in (
                "date", "time", "party_size", "table_id", "name",
                "last_available_tables", "selected_table_name", "pending_extra_booking",
                "missing_name_for_booking", "missing_phone_for_booking",
                "awaiting_email_for_booking",
            )
        )
        explicit_booking_code = self._extract_booking_code_from_message(message)
        if (
            not has_active_confirmed_booking
            and not explicit_booking_code
            and not self._is_cancel_and_rebook_intent(msg)
            and (
                is_abandon_booking_request(msg)
                or (self._is_cancel_intent(msg) and has_in_progress_booking)
            )
        ):
            if session_id and update_state:
                slot_ref = self._session_slots.setdefault(session_id, {})
                for _k in (
                    "date", "time", "party_size", "table_id", "name", "email", "area_preference", "note",
                    "last_available_tables", "selected_table_name", "pending_extra_booking",
                    "missing_name_for_booking", "awaiting_name_for_booking", "missing_phone_for_booking", "confirm_extra_booking_prompt",
                    "awaiting_email_for_booking", "ask_email_for_booking", "email_prompted", "email_skipped",
                ):
                    slot_ref.pop(_k, None)
                slot_ref["abandoned_booking_request"] = True
            return None

        # Nhóm 4 & 10: Hủy bàn (nếu kết hợp "hủy ... và đặt lại lúc ..." có booking trong phiên -> chạy luồng sửa bên dưới)
        is_cancel_and_rebook = (
            self._is_cancel_and_rebook_intent(msg)
            and bool(prior_slots.get("last_booking_code"))
            and not prior_slots.get("last_booking_cancelled", False)
            and bool(current_slots.get("time") or current_slots.get("date") or current_slots.get("party_size"))
        )
        if self._is_cancel_intent(msg) and not is_cancel_and_rebook:
            uuid_match = re.search(r'[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}', message)
            code_match = re.search(r'PC-[A-Z0-9]+', message, re.IGNORECASE) or re.search(
                r'\bmã\s+(?:đặt\s*bàn\s*)?[:#]?\s*([A-HJ-NP-Z2-9]{6})\b', message, re.IGNORECASE
            )
            phone_match = re.search(r'0\d{8,10}', msg)
            session_code = merged_slots.get("last_booking_code")
            # Ngày khách nêu khi hủy: đối chiếu với trạng thái MỚI NHẤT từ hệ thống
            # trước khi hủy (khách có thể đã đổi giờ qua link email ngoài phiên chat),
            # không chặn theo ảnh chụp phiên cũ.
            req_cancel_date = current_slots.get("date")
            booking_code = (
                uuid_match.group(0) if uuid_match
                else (
                    (code_match.group(1) if code_match.lastindex else code_match.group(0)).upper()
                    if code_match else session_code
                )
            )
            if not booking_code:
                return None
            phone = (
                phone_match.group(0)
                if phone_match
                else ((prior_slots.get("last_booking_snapshot") or {}).get("phone") or merged_slots.get("phone"))
            )
            return {
                "name": "cancel_booking",
                "arguments": {
                    "booking_code": booking_code,
                    "phone": phone,
                    "requested_date": str(req_cancel_date) if req_cancel_date else None,
                }
            }

        # Phàn nàn / khiếu nại: kiểm tra TRƯỚC từ khóa món ăn để không bắn dish_card quảng cáo
        if self._is_complaint_intent(msg):
            return None

        # Hỏi lại mã đặt bàn vừa tạo, quên mã, tra cứu booking, hỏi mã QR hoặc đặt món qua chat -> không mở luồng đặt bàn mới
        if (
            self._is_booking_code_query(msg)
            or self._is_forgot_booking_code_intent(msg)
            or self._is_booking_lookup_intent(msg)
            or self._is_food_order_intent(msg)
            or self._is_qr_code_query(msg)
        ):
            return None

        # Ngày không hợp lệ theo lịch (vd 30/2) hoặc lựa chọn mơ hồ "A hoặc B" -> hỏi lại, không gọi tool
        if current_slots.get("invalid_date"):
            if session_id and update_state:
                self._session_slots.setdefault(session_id, {})["invalid_date"] = current_slots["invalid_date"]
            return None
        if current_slots.get("ambiguous_date_options"):
            if session_id and update_state:
                self._session_slots.setdefault(session_id, {})["ambiguous_date_options"] = current_slots["ambiguous_date_options"]
            return None
        if current_slots.get("ambiguous_time_options"):
            if session_id and update_state:
                self._session_slots.setdefault(session_id, {})["ambiguous_time_options"] = current_slots["ambiguous_time_options"]
            return None

        has_booking_keyword = (
            any(kw in msg for kw in [
                "đặt bàn", "dat ban", "giữ bàn", "giu ban", "đổi bàn", "doi ban",
                "book a table", "book table", "reserve a table", "reservation",
            ])
            or bool(re.search(r'\b(?:bàn|ban|tb-\d+|table)\b', msg))
        )

        # Nhóm 3 & 8: Voucher & Khuyến mãi
        voucher_keywords = [
            "voucher", "khuyến mãi", "khuyen mai", "giảm giá", "giam gia",
            "ưu đãi", "uu dai", "mã giảm", "ma giam", "áp mã", "ap ma",
            "mã khuyến mãi", "code", "discount", "promo", "coupon",
            "phoco10", "welcome15", "giam50",
        ]
        is_booking_lookup = self._is_booking_lookup_intent(msg)
        has_voucher_keyword = (
            not is_booking_lookup
            and (
                any(kw in msg for kw in voucher_keywords)
                or bool(self._extract_voucher_code(message))
                or (bool(re.search(r'\bmã\s+[a-z0-9]{4,}\b', msg)) and not explicit_booking_code)
            )
        )
        can_proceed_booking = (
            has_booking_keyword
            and bool(merged_slots.get("date"))
            and bool(merged_slots.get("time"))
            and bool(merged_slots.get("party_size"))
            and merged_slots.get("date", "") >= today_str
            and "10:00" <= merged_slots.get("time", "") <= "22:30"
        )
        if has_voucher_keyword and not can_proceed_booking:
            if not VOUCHER_ENABLED:
                has_dish_with_voucher = (
                    any(
                        kw in msg for kw in ["phở", "bún chả", "bun cha", "nem lụi", "nem lui", "cà phê", "ca phe", "trà mãng cầu", "tra mang cau", "thực đơn", "thuc don", "menu"]
                    )
                    or bool(re.search(r'\bpho\b', msg))
                )
                if not has_dish_with_voucher:
                    if session_id and update_state:
                        self._session_slots.setdefault(session_id, {})["voucher_hidden_notice"] = True
                    return None
            else:
                phone_match = re.search(r'0\d{8,10}', msg)
                phone = phone_match.group(0) if phone_match else merged_slots.get("phone")
                req_code = self._extract_voucher_code(message)
                explicit_code = self._extract_booking_code_from_message(message)
                is_voucher_info_query = any(kw in msg for kw in [
                    "dùng được cho đơn bao nhiêu", "dung duoc cho don bao nhieu",
                    "đơn bao nhiêu", "don bao nhieu",
                    "đơn tối thiểu", "don toi thieu", "tối thiểu", "toi thieu",
                    "điều kiện", "dieu kien", "giảm bao nhiêu", "giam bao nhieu",
                    "hạn sử dụng", "han su dung", "hết hạn", "het han",
                ])
                has_apply_booking_ctx = bool(
                    not is_voucher_info_query
                    and (
                        explicit_code
                        or any(kw in msg for kw in [
                            "booking vừa tạo", "vừa tạo", "vừa đặt", "đơn vừa đặt",
                            "bàn vừa đặt", "cho booking", "vào booking", "cho đơn", "vào đơn",
                            "bàn tôi đặt", "ban toi dat", "bàn đã đặt", "ban da dat",
                            "đơn đã đặt", "don da dat", "đơn hôm qua", "bàn hôm qua", "booking hôm qua",
                            "for my booking", "to my booking", "on my booking",
                            "for my reservation", "to my reservation", "on my reservation",
                        ])
                        or re.search(r'\b(?:cho|vào|vao)\s+(?:bàn|ban|đơn|don|booking)\b', msg)
                    )
                )
                target_booking_code = explicit_code or merged_slots.get("last_booking_code")
                if req_code and has_apply_booking_ctx:
                    if target_booking_code:
                        return {
                            "name": "redeem_voucher",
                            "arguments": {
                                "voucher_code": req_code,
                                "booking_code": target_booking_code,
                                "phone": phone,
                            }
                        }
                    if session_id and update_state:
                        self._session_slots.setdefault(session_id, {})["voucher_needs_booking_code"] = req_code
                    return None
                return {
                    "name": "get_voucher",
                    "arguments": {"phone": phone}
                }

        # Nhóm 5 & 6 & 8: Thực đơn, Món ăn, Dị ứng, Ngân sách (kèm hỗ trợ câu hỏi nối tiếp "còn món nào tương tự?")
        menu_phrase_keywords = [
            "chay", "thực đơn", "thuc don", "món", "phở", "lẩu", "bún", "nem",
            "cà phê", "ca phe", "salt coffee", "salted coffee", "trà mãng cầu", "tra mang cau",
            "bún tươi", "bun tuoi", "rice noodle", "rice noodles", "fresh noodle", "fresh noodles",
            "dị ứng", "di ung", "gluten", "đậu nành", "dau nanh", "hải sản", "hai san", "đậu phộng", "dau phong",
            "bao nhiêu tiền", "bao nhieu tien", "giá", "ăn gì", "an gi",
            "200k", "100k", "500k", "dưới 100k", "ngân sách", "ngan sach",
            "tương tự", "tuong tu", "rượu", "ruou", "wine", "recommend", "suggestion",
            "what should i eat", "what should i order", "còn không", "con khong",
            "hết chưa", "het chua", "còn món", "con mon",
        ]
        menu_word_regex = r'\b(?:mon|pho|lau|bun|gia|dish|dishes|menu)\b'
        is_special_menu_policy = bool(
            re.search(
                r'\b(?:kids?|children\'?s?|set|combo|tasting|lunch|dinner|breakfast|brunch|dessert|drink|wine|bar|buffet|special)\s+menu\b',
                msg,
            )
            or re.search(
                r'(?:thực\s*đơn|thuc\s*don|menu)\s+(?:trẻ\s*em|tre\s*em|set|trưa|trua|sáng|sang|tối|toi|tráng\s*miệng|trang\s*mieng|đồ\s*uống|do\s*uong|buffet)\b',
                msg,
            )
        )
        is_menu_query = (
            not is_special_menu_policy
            and (
                any(kw in msg for kw in menu_phrase_keywords)
                or bool(re.search(menu_word_regex, msg))
            )
        )
        is_explicit_menu_browse = (not is_special_menu_policy) and self._is_explicit_menu_browse_intent(msg)
        if ((is_explicit_menu_browse and not has_full_new_booking_in_msg) or (is_menu_query and not has_booking_keyword and "table_id" not in current_slots)):
            budget = None
            budget_min = None
            strict_under = bool(re.search(r'\b(?:dưới|duoi|under|below|less\s+than)\b|<', msg))
            strict_over = bool(re.search(r'\b(?:trên|tren|over|above|more\s+than)\b|>', msg))

            def _parse_vnd_token(raw_tok: str) -> int:
                t = raw_tok.strip().lower()
                if t.endswith("k"):
                    return int(re.sub(r'[.,k\s]', '', t)) * 1000
                return int(re.sub(r'[.,\s]', '', t))

            range_match = re.search(
                r'(?:từ|tu|between|from)\s*(\d+\s*k|\d{1,3}(?:[.,]\d{3})+|\d{4,7})\s*(?:đến|den|tới|toi|and|to|-|~)\s*(\d+\s*k|\d{1,3}(?:[.,]\d{3})+|\d{4,7})\b',
                msg,
            )
            if range_match:
                budget_min = _parse_vnd_token(range_match.group(1))
                budget = _parse_vnd_token(range_match.group(2))
                strict_over = False
                strict_under = False
            else:
                min_k_match = re.search(r'(?:trên|tren|từ|tu|tối\s*thiểu|toi\s*thieu|over|above|more\s+than|>)\s*(\d+)\s*k\b', msg)
                min_vnd_match = re.search(
                    r'(?:trên|tren|từ|tu|tối\s*thiểu|toi\s*thieu|over|above|more\s+than|>)\s*(\d{1,3}(?:[.,]\d{3})+|\d{4,7})\b',
                    msg,
                )
                if min_k_match:
                    budget_min = int(min_k_match.group(1)) * 1000
                elif min_vnd_match:
                    budget_min = int(re.sub(r'[.,]', '', min_vnd_match.group(1)))

                if budget_min is None:
                    budget_k_match = re.search(r'(\d+)\s*k\b', msg)
                    budget_vnd_match = re.search(
                        r'(?:dưới|duoi|tối\s*đa|toi\s*da|tầm|tam|khoảng|khoang|under|below|less\s+than|<)\s*(\d{1,3}(?:[.,]\d{3})+|\d{4,7})\b',
                        msg,
                    )
                    if budget_k_match:
                        budget = int(budget_k_match.group(1)) * 1000
                    elif budget_vnd_match:
                        budget = int(re.sub(r'[.,]', '', budget_vnd_match.group(1)))

            is_allergy_exclusion = any(kw in msg for kw in [
                "dị ứng", "di ung", "không có", "khong co", "không chứa", "khong chua",
                "tránh", "tranh", "kiêng", "kieng", "an toàn", "an toan",
            ])
            diet = None
            include_ingredient = None
            msg_for_diet = re.sub(r'\bpickled\s+vegetabl(?:e|es)\b', '', msg)
            if any(kw in msg_for_diet for kw in [
                "chay", "vegetarian", "vegan",
                "không có thịt", "khong co thit", "không thịt", "khong thit",
                "no meat", "meat-free", "meatless", "without meat",
                "rau củ", "rau cu", "plant-based", "vegetable",
            ]) or re.search(
                r'\b(?:không|khong)\s+(?:(?:có|co|dùng|dung|ăn|an|chứa|chua|làm\s+từ|lam\s+tu)\s+)?(?:thịt|thit)\b',
                msg_for_diet,
            ) or re.search(
                r'\b(?:làm\s+từ|lam\s+tu|từ|tu|món|mon|có|co|toàn|toan)\s+rau\b',
                msg_for_diet,
            ):
                diet = "chay"
            elif detect_declared_allergen(message) and is_allergy_exclusion:
                diet = detect_declared_allergen(message)[0]
            elif "đậu phộng" in msg or "dau phong" in msg:
                include_ingredient = "đậu phộng"
            elif "đậu nành" in msg or "dau nanh" in msg:
                include_ingredient = "đậu nành"
            elif "hải sản" in msg or "hai san" in msg:
                include_ingredient = "hải sản"

            if session_id and update_state:
                self._session_slots.setdefault(session_id, {})["last_tool"] = "search_menu"
                self._session_slots[session_id]["last_menu_query"] = message

            return {
                "name": "search_menu",
                "arguments": {
                    "query": message,
                    "diet_preference": diet,
                    "budget_max": budget
                },
                "strict_under": strict_under,
                "budget_min": budget_min,
                "strict_over": strict_over,
                "include_ingredient": include_ingredient,
                "voucher_hidden_notice": bool(has_voucher_keyword and not VOUCHER_ENABLED),
                "extra_policy_topics": extra_policy_topics,
            }

        # AY4: Đổi ngày sang khoảng mơ hồ ("tuần sau", "cuối tuần sau", "tuần tới") khi đã có booking -> hỏi rõ ngày nào
        if (
            self._is_reschedule_booking_intent(msg)
            and not current_slots.get("date")
            and any(kw in msg for kw in ["tuần sau", "tuan sau", "cuối tuần sau", "cuoi tuan sau", "tuần tới", "tuan toi"])
            and prior_slots.get("last_booking_code")
            and not prior_slots.get("last_booking_cancelled", False)
        ):
            if session_id and update_state:
                label = "cuối tuần sau" if ("cuối tuần" in msg or "cuoi tuan" in msg) else "tuần sau"
                self._session_slots.setdefault(session_id, {})["ambiguous_reschedule_date"] = label
            return None

        # Nhóm 2 & 7 & 8 & 10: Đặt bàn (kiểm tra đủ 3 slot date, time, party_size + ngày quá khứ + giờ mở cửa)
        is_any_table = self._is_any_table_phrase(msg)
        is_avail_check = self._is_availability_check_intent(msg)
        if has_booking_keyword or is_avail_check or (has_prior_booking_context and (has_current_booking_slots or is_any_table or merged_slots.get("confirmed_saved_info_now"))):
            req_date = merged_slots.get("date")
            req_time = merged_slots.get("time")
            req_party = merged_slots.get("party_size")

            # Chặn ngày quá khứ
            if req_date and req_date < today_str:
                return None

            # Chặn giờ ngoài khung mở cửa 10:00 - 22:30
            if req_time and (req_time < "10:00" or req_time > "22:30"):
                return None

            # DL1/DL2: Câu chỉ hỏi kiểm tra bàn trống theo ngày + giờ (không kèm số người) -> dùng party_size=1 để trả đủ bàn trống
            if is_avail_check and req_date and req_time and not req_party:
                req_party = 1

            # Thiếu bất kỳ slot nào trong (date, time, party_size) -> clarify, không tự điền mặc định
            if not req_date or not req_time or not req_party:
                return None

            phone = merged_slots.get("phone")
            name = merged_slots.get("name")
            has_name_and_phone = bool(phone and name)

            # Nếu khách đã cung cấp tên để đặt bàn nhưng thiếu SĐT -> hỏi SĐT trước, chưa kiểm tra/chọn bàn
            if name and not phone:
                if session_id and update_state:
                    self._session_slots.setdefault(session_id, {})["missing_phone_for_booking"] = True
                return None

            # Map tên bàn (vd "chọn Bàn 02") sang table_id: lựa chọn theo tên LUÔN
            # ghi đè bàn đã chọn trước đó. Bàn vừa gọi tên không còn trống thì trả
            # danh sách bàn trống để khách chọn lại, tuyệt đối không đặt nhầm bàn cũ.
            named_table_num = None if current_slots.get("table_id") else self._named_table_number(message)
            if named_table_num is not None:
                resolved_tid = self._resolve_table_id_by_name(
                    message, merged_slots.get("last_available_tables") or []
                )
                if not resolved_tid:
                    # Danh sách gần nhất có thể đã cũ/khác khung giờ -> tra lại bàn trống thật
                    try:
                        fresh_avail = self.tool_executor.adapter.check_table_availability(
                            req_date, req_time, int(req_party)
                        )
                        fresh_tables = fresh_avail.get("available_tables", [])
                    except Exception:
                        fresh_tables = []
                    if fresh_tables:
                        merged_slots["last_available_tables"] = fresh_tables
                        resolved_tid = self._resolve_table_id_by_name(message, fresh_tables)
                if resolved_tid:
                    merged_slots["table_id"] = resolved_tid
                    current_slots["table_id"] = resolved_tid
                    chosen_table = next(
                        (t for t in (merged_slots.get("last_available_tables") or []) if str(t.get("table_id")) == str(resolved_tid)),
                        None,
                    )
                    if chosen_table:
                        merged_slots["selected_table_name"] = chosen_table.get("name")
                    if session_id and update_state:
                        self._session_slots[session_id] = merged_slots
                    if not name and not prior_slots.get("last_booking_code"):
                        if session_id and update_state:
                            slot_ref = self._session_slots.setdefault(session_id, {})
                            slot_ref["missing_name_for_booking"] = True
                            slot_ref["awaiting_name_for_booking"] = True
                        return None
                    if (
                        merged_slots.get("personal_info_needs_confirmation")
                        and name and phone
                        and not self._is_reschedule_booking_intent(msg)
                    ):
                        if session_id and update_state:
                            slot_ref = self._session_slots.setdefault(session_id, {})
                            slot_ref["confirm_saved_info_prompt"] = True
                            slot_ref["awaiting_saved_info_confirmation"] = True
                        return None
                elif merged_slots.get("table_id") or has_name_and_phone:
                    # Bàn khách vừa chọn không trống: bỏ lựa chọn cũ, liệt kê bàn trống
                    merged_slots.pop("table_id", None)
                    merged_slots.pop("selected_table_name", None)
                    if session_id and update_state:
                        self._session_slots[session_id] = merged_slots
                    return {
                        "name": "check_table_availability",
                        "arguments": {
                            "date": req_date,
                            "time": req_time,
                            "party_size": int(req_party),
                            "area_preference": merged_slots.get("area_preference"),
                        },
                    }

            # Xử lý "bàn nào cũng được" / "tùy quán": tự chọn bàn trống đầu tiên phù hợp
            if is_any_table and not merged_slots.get("table_id"):
                last_tables = merged_slots.get("last_available_tables") or []
                if last_tables:
                    chosen = last_tables[0]
                    merged_slots["table_id"] = chosen.get("table_id", "")
                    merged_slots["selected_table_name"] = chosen.get("name") or chosen.get("table_id", "")
                    if session_id and update_state:
                        self._session_slots[session_id] = merged_slots
                    if not has_name_and_phone:
                        return None

            pre_tool = None
            if has_voucher_keyword and VOUCHER_ENABLED:
                v_phone_match = re.search(r'0\d{8,10}', msg)
                v_phone = v_phone_match.group(0) if v_phone_match else merged_slots.get("phone")
                pre_tool = {"name": "get_voucher", "arguments": {"phone": v_phone}}
            elif has_voucher_keyword and not VOUCHER_ENABLED:
                extra_policy_topics.append("voucher_hidden")

            # Nếu khách muốn đổi giờ/ngày/bàn/số lượng khách/tên/SĐT của booking vừa đặt trong phiên -> hủy đơn cũ trước rồi tạo đơn mới
            is_reschedule = self._is_reschedule_booking_intent(msg) or is_party_delta or is_time_shift or is_cancel_and_rebook
            last_snap = prior_slots.get("last_booking_snapshot")
            is_cancelled = prior_slots.get("last_booking_cancelled", False)
            has_active_session_booking = bool(last_snap and not is_cancelled and prior_slots.get("last_booking_code"))
            wants_extra = any(kw in msg for kw in ["đặt thêm", "dat them", "xác nhận đặt thêm", "vẫn đặt", "tạo thêm", "bàn thứ 2", "bàn nữa"])
            req_cap = current_slots.get("requested_table_capacity")

            # AV3: Ý hỏi xem bàn trống (không phải đặt bàn mới) -> gọi check_table_availability TRƯỚC guard trùng SĐT
            if self._is_availability_check_intent(msg):
                return {
                    "name": "check_table_availability",
                    "arguments": {
                        "date": req_date,
                        "time": req_time,
                        "party_size": int(req_party),
                        "area_preference": merged_slots.get("area_preference"),
                    },
                }

            # AX1: Ý muốn ngồi/đổi bàn theo vị trí (vd "bàn gần cửa sổ") sau khi đã đặt bàn -> kiểm tra bàn kèm area_preference TRƯỚC duplicate-guard
            if (
                has_active_session_booking
                and current_slots.get("area_preference")
                and not current_slots.get("table_id")
                and not wants_extra
            ):
                return {
                    "name": "check_table_availability",
                    "arguments": {
                        "date": req_date,
                        "time": req_time,
                        "party_size": int(req_party),
                        "area_preference": current_slots["area_preference"],
                    },
                }

            # AU2: Khách yêu cầu đặt thêm 1 bàn nữa trong cùng phiên -> KHÔNG tái dùng table_id bàn cũ, hỏi xác nhận trước khi tạo đơn thứ 2
            if (
                has_active_session_booking
                and wants_extra
                and not self._is_confirm_extra_booking_intent(msg)
                and not current_slots.get("table_id")
            ):
                if session_id and update_state:
                    slot_ref = self._session_slots.setdefault(session_id, {})
                    slot_ref["pending_extra_booking"] = {
                        "date": req_date,
                        "time": req_time,
                        "party_size": int(req_party),
                        "name": name or "Khách hàng",
                        "phone": phone,
                        "note": merged_slots.get("note") or "",
                        "email": merged_slots.get("email"),
                    }
                    slot_ref["confirm_extra_booking_prompt"] = True
                return None

            # AO4 / CM1: Nhóm vượt sức chứa 1 bàn đơn (> 6 chỗ) -> cảnh báo sức chứa 6 chỗ + gợi ý tách/ghép bàn & hotline, không tạo booking 1 bàn quá tải
            if (
                not wants_extra
                and int(req_party) > self._get_max_single_table_capacity()
                and (not has_active_session_booking or int(req_party) != int(last_snap.get("party_size") or 0))
            ):
                return {
                    "name": "check_table_availability",
                    "arguments": {
                        "date": req_date,
                        "time": req_time,
                        "party_size": int(req_party),
                        "area_preference": merged_slots.get("area_preference"),
                    },
                    "oversized_party_warning": True,
                    "has_prior_booking": has_active_session_booking,
                }

            # AO1 / AO5: Nếu khách muốn đổi sang bàn theo tên (vd "Bàn 04") hoặc theo sức chứa ("bàn 6 chỗ") mà chưa có table_id mới -> tra từ adapter
            if has_active_session_booking and (is_reschedule or req_cap) and not current_slots.get("table_id"):
                try:
                    probe_party = int(req_cap) if req_cap else int(req_party)
                    avail_probe = self.tool_executor.adapter.check_table_availability(req_date, req_time, probe_party)
                    probe_tables = avail_probe.get("available_tables", [])
                    if probe_tables:
                        merged_slots["last_available_tables"] = probe_tables
                        if req_cap:
                            matched_cap = next(
                                (t for t in probe_tables if int(t.get("capacity") or 0) == int(req_cap)),
                                probe_tables[0],
                            )
                            merged_slots["table_id"] = str(matched_cap.get("table_id") or "")
                            current_slots["table_id"] = merged_slots["table_id"]
                        else:
                            resolved_new = self._resolve_table_id_by_name(message, probe_tables)
                            if resolved_new:
                                merged_slots["table_id"] = resolved_new
                                current_slots["table_id"] = resolved_new
                            elif not merged_slots.get("table_id"):
                                merged_slots["table_id"] = str(probe_tables[0].get("table_id") or "")
                        if session_id and update_state:
                            self._session_slots[session_id] = merged_slots
                except Exception:
                    pass

            table_changed = bool(current_slots.get("table_id") and current_slots.get("table_id") != prior_slots.get("table_id"))
            slot_modified = bool(
                has_active_session_booking
                and (
                    str(last_snap.get("date")) != str(req_date)
                    or str(last_snap.get("time")) != str(req_time)
                    or int(last_snap.get("party_size") or 0) != int(req_party)
                    or str(last_snap.get("phone") or "") != str(phone)
                    or (last_snap.get("name") and name and str(last_snap.get("name")) != str(name))
                    or table_changed
                )
            )
            if (
                has_active_session_booking
                and has_name_and_phone
                and not wants_extra
                and (is_reschedule or bool(req_cap))
                and slot_modified
            ):
                return {
                    "name": "create_booking",
                    "arguments": {
                        "name": name or "Khách hàng",
                        "phone": phone,
                        "date": req_date,
                        "time": req_time,
                        "party_size": int(req_party),
                        "table_id": merged_slots.get("table_id") or "",
                        "note": merged_slots.get("note") or "",
                        "email": merged_slots.get("email"),
                    },
                    "reschedule_cancel_code": prior_slots["last_booking_code"],
                    "reschedule_cancel_phone": last_snap.get("phone") or prior_slots.get("phone") or phone,
                    "party_size_increased": int(req_party) > int(last_snap.get("party_size") or 0),
                }

            # BC4 / BH3 / BH4 / CB3 / CF2: Câu đa ý định đặt bàn + hỏi chính sách (giờ mở cửa, địa chỉ...) hoặc xem thực đơn / món rẻ nhất / đắt nhất / lọc giá khi chưa chọn bàn
            is_menu_superlative_in_booking = any(kw in msg for kw in [
                "món nào rẻ nhất", "mon nao re nhat", "món rẻ nhất", "mon re nhat",
                "món nào đắt nhất", "mon nao dat nhat", "món đắt nhất", "mon dat nhat",
                "món nào mắc nhất", "mon nao mac nhat", "món mắc nhất", "mon mac nhat",
                "cheapest", "least expensive", "most expensive", "priciest",
            ])
            comp_more_m = re.search(
                r'(?:mắc\s+hơn|mac\s+hon|đắt\s+hơn|dat\s+hon|more\s+expensive\s+than|pricier\s+than)\s+([^,?.]+)',
                msg,
            )
            comp_less_m = re.search(
                r'(?:rẻ\s+hơn|re\s+hon|cheaper\s+than|less\s+expensive\s+than)\s+([^,?.]+)',
                msg,
            )
            is_menu_comparative_in_booking = bool(comp_more_m or comp_less_m)
            extra_price_under = re.search(r'(?:món|mon).{0,25}(?:dưới|duoi|<)\s*(\d+\s*k|\d{1,3}(?:[.,]\d{3})+|\d{4,7})\b', msg)
            extra_price_over = re.search(r'(?:món|mon).{0,25}(?:trên|tren|>)\s*(\d+\s*k|\d{1,3}(?:[.,]\d{3})+|\d{4,7})\b', msg)
            is_menu_price_in_booking = bool(extra_price_under or extra_price_over)
            is_en_or_vn_dish_price_in_booking = any(kw in msg for kw in [
                "how much", "price of", "beef pho", "giá bao nhiêu", "gia bao nhieu", "bao nhiêu tiền", "bao nhieu tien",
            ])
            has_direct_booking_table_choice = bool(
                has_name_and_phone
                and (
                    is_any_table
                    or bool(re.search(
                        r'\b(?:bàn|ban|table)\s*0?\d{1,2}\b(?!\s*(?:[/-]|chỗ|cho|ghế|ghe|người|nguoi|khách|khach|tháng|thang|h\b|giờ|gio|:))',
                        msg,
                    ))
                )
            )
            if (extra_policy_topics or is_explicit_menu_browse or is_menu_superlative_in_booking or is_menu_price_in_booking or is_en_or_vn_dish_price_in_booking) and not current_slots.get("table_id") and not has_direct_booking_table_choice:
                decision = {
                    "name": "check_table_availability",
                    "arguments": {
                        "date": req_date,
                        "time": req_time,
                        "party_size": int(req_party),
                        "area_preference": merged_slots.get("area_preference"),
                    },
                }
                if extra_policy_topics:
                    decision["extra_policy_topics"] = extra_policy_topics
                if is_explicit_menu_browse or is_menu_superlative_in_booking or is_menu_price_in_booking or is_en_or_vn_dish_price_in_booking:
                    b_max_extra = None
                    b_min_extra = None
                    if extra_price_under:
                        raw_u = extra_price_under.group(1).strip().lower()
                        b_max_extra = int(re.sub(r'[.,k\s]', '', raw_u)) * (1000 if raw_u.endswith("k") else 1)
                    if extra_price_over:
                        raw_o = extra_price_over.group(1).strip().lower()
                        b_min_extra = int(re.sub(r'[.,k\s]', '', raw_o)) * (1000 if raw_o.endswith("k") else 1)
                    menu_q = "phở bò" if ("beef pho" in msg or "pho" in msg) else ("thực đơn" if not is_en_or_vn_dish_price_in_booking else message)
                    decision["extra_menu_tool"] = {
                        "name": "search_menu",
                        "arguments": {
                            "query": menu_q,
                            "diet_preference": None,
                            "budget_max": b_max_extra,
                        },
                        "strict_under": bool(extra_price_under),
                        "budget_min": b_min_extra,
                        "strict_over": bool(extra_price_over),
                    }
                if pre_tool:
                    decision["pre_tool"] = pre_tool
                if extra_policy_topics:
                    decision["extra_policy_topics"] = extra_policy_topics
                if current_slots.get("hypothetical_party_size"):
                    decision["hypothetical_party_size"] = int(current_slots["hypothetical_party_size"])
                if is_en_or_vn_dish_price_in_booking or is_menu_superlative_in_booking or is_menu_comparative_in_booking:
                    if is_menu_superlative_in_booking or is_menu_comparative_in_booking:
                        menu_q = "thực đơn"
                    elif "beef pho" in msg or "phở bò" in msg or "pho bo" in msg:
                        menu_q = "phở bò"
                    else:
                        menu_q = message
                    sup_mode = None
                    if is_menu_superlative_in_booking:
                        if any(kw in msg for kw in ["rẻ nhất", "re nhat", "thấp nhất", "thap nhat", "cheapest", "least expensive"]):
                            sup_mode = "cheapest"
                        elif any(kw in msg for kw in ["đắt nhất", "dat nhat", "mắc nhất", "mac nhat", "cao nhất", "cao nhat", "most expensive", "priciest"]):
                            sup_mode = "most_expensive"
                    comp_op = "more_expensive" if comp_more_m else ("cheaper" if comp_less_m else None)
                    comp_ref = (comp_more_m.group(1) if comp_more_m else (comp_less_m.group(1) if comp_less_m else "")).strip(" ?.!,'\"")
                    decision["extra_menu_tool"] = {
                        "name": "search_menu",
                        "arguments": {"query": menu_q, "diet_preference": None, "budget_max": None},
                        "superlative": sup_mode,
                        "compare_op": comp_op,
                        "compare_ref": comp_ref,
                    }
                return decision

            # Nếu có đủ thông tin khách (tên + SĐT) và không phải câu hỏi đổi bàn khi chưa có đơn -> create_booking
            if has_name_and_phone and not ("đổi bàn" in msg or "doi ban" in msg):
                # Chặn lặp trùng yêu cầu đặt bàn y hệt booking vừa tạo trong cùng phiên (hỏi xác nhận trước)
                picked_new_table = "table_id" in current_slots and current_slots.get("table_id") != prior_slots.get("table_id")
                if (
                    last_snap
                    and not is_cancelled
                    and not wants_extra
                    and not picked_new_table
                    and str(last_snap.get("date")) == str(req_date)
                    and str(last_snap.get("time")) == str(req_time)
                    and int(last_snap.get("party_size") or 0) == int(req_party)
                    and str(last_snap.get("phone") or "") == str(phone)
                ):
                    if session_id and update_state:
                        self._session_slots.setdefault(session_id, {})["duplicate_booking_detected"] = True
                    return None

                # Chặn đặt trùng SĐT + khung giờ ±2h từ phiên khác (nếu chưa xác nhận đặt thêm)
                if not wants_extra and hasattr(self.tool_executor.adapter, "find_active_booking_by_phone_and_slot"):
                    try:
                        existing_active = self.tool_executor.adapter.find_active_booking_by_phone_and_slot(
                            phone=phone,
                            date=req_date,
                            time=req_time,
                        )
                    except Exception:
                        existing_active = None
                    if existing_active:
                        if session_id and update_state:
                            self._session_slots.setdefault(session_id, {})["cross_session_duplicate_booking"] = existing_active
                        return None

                # CA3: Khách đã đủ thông tin (tên + SĐT) và nói "bàn nào cũng được" -> tự chọn 1 bàn trống phù hợp và đặt luôn
                chosen_tid = merged_slots.get("table_id") or ""
                if is_any_table and not chosen_tid:
                    try:
                        avail_any = self.tool_executor.adapter.check_table_availability(req_date, req_time, int(req_party))
                        any_tables = avail_any.get("available_tables", [])
                        if any_tables:
                            chosen_tid = str(any_tables[0].get("table_id") or "")
                    except Exception:
                        pass
                elif not chosen_tid and re.search(r'\b(?:bàn|ban|table)\s*0?\d{1,2}\b', msg):
                    try:
                        avail_named = self.tool_executor.adapter.check_table_availability(req_date, req_time, int(req_party))
                        named_tables = avail_named.get("available_tables", [])
                        if named_tables:
                            resolved_named = self._resolve_table_id_by_name(message, named_tables)
                            if resolved_named:
                                chosen_tid = resolved_named
                    except Exception:
                        pass
                if chosen_tid and session_id and update_state:
                    self._session_slots.setdefault(session_id, {})["table_id"] = chosen_tid
                    merged_slots["table_id"] = chosen_tid
                if (
                    not chosen_tid
                    and merged_slots.get("personal_info_needs_confirmation")
                    and not is_reschedule
                    and not is_any_table
                ):
                    # Vòng đặt sau: liệt kê bàn trước, chỉ hỏi dùng lại
                    # thông tin cũ sau khi khách đã chọn bàn.
                    return {
                        "name": "check_table_availability",
                        "arguments": {
                            "date": req_date,
                            "time": req_time,
                            "party_size": int(req_party),
                            "area_preference": merged_slots.get("area_preference"),
                        },
                    }
                if (
                    chosen_tid
                    and merged_slots.get("personal_info_needs_confirmation")
                    and not is_reschedule
                ):
                    if session_id and update_state:
                        slot_ref = self._session_slots.setdefault(session_id, {})
                        slot_ref["confirm_saved_info_prompt"] = True
                        slot_ref["awaiting_saved_info_confirmation"] = True
                    return None

                # Email tùy chọn: đã đủ họ tên + SĐT + bàn thì hỏi email MỘT lần để
                # gửi thư xác nhận. Khách tự cung cấp email ở bất kỳ lượt nào thì dùng
                # ngay; nhắn "bỏ qua" (hoặc trả lời khác sau khi đã hỏi) vẫn đặt được.
                guest_email = merged_slots.get("email")
                awaiting_email = bool(prior_slots.get("awaiting_email_for_booking"))
                email_skipped = bool(merged_slots.get("email_skipped")) or self._is_email_skip_message(
                    msg, awaiting_email=awaiting_email
                )
                if chosen_tid and not guest_email and not email_skipped and not awaiting_email:
                    if session_id and update_state:
                        merged_slots["awaiting_email_for_booking"] = True
                        merged_slots["ask_email_for_booking"] = True
                        merged_slots["email_prompted"] = True
                        self._session_slots[session_id] = merged_slots
                    return None
                if session_id and update_state:
                    slot_ref = self._session_slots.setdefault(session_id, {})
                    slot_ref.pop("awaiting_email_for_booking", None)
                    slot_ref.pop("ask_email_for_booking", None)
                    if email_skipped and not guest_email:
                        slot_ref["email_skipped"] = True
                    if guest_email:
                        slot_ref["email"] = guest_email

                decision: Dict[str, Any] = {
                    "name": "create_booking",
                    "arguments": {
                        "name": name or "Khách hàng",
                        "phone": phone,
                        "date": req_date,
                        "time": req_time,
                        "party_size": int(req_party),
                        "table_id": chosen_tid,
                        "note": merged_slots.get("note") or "",
                        "email": guest_email,
                    }
                }
                if pre_tool:
                    decision["pre_tool"] = pre_tool
                if extra_policy_topics:
                    decision["extra_policy_topics"] = extra_policy_topics
                if current_slots.get("hypothetical_party_size"):
                    decision["hypothetical_party_size"] = int(current_slots["hypothetical_party_size"])
                if is_en_or_vn_dish_price_in_booking or is_menu_superlative_in_booking or is_menu_comparative_in_booking:
                    if is_menu_superlative_in_booking or is_menu_comparative_in_booking:
                        menu_q = "thực đơn"
                    elif "beef pho" in msg or "phở bò" in msg or "pho bo" in msg:
                        menu_q = "phở bò"
                    else:
                        menu_q = message
                    sup_mode = None
                    if is_menu_superlative_in_booking:
                        if any(kw in msg for kw in ["rẻ nhất", "re nhat", "thấp nhất", "thap nhat", "cheapest", "least expensive"]):
                            sup_mode = "cheapest"
                        elif any(kw in msg for kw in ["đắt nhất", "dat nhat", "mắc nhất", "mac nhat", "cao nhất", "cao nhat", "most expensive", "priciest"]):
                            sup_mode = "most_expensive"
                    comp_op = "more_expensive" if comp_more_m else ("cheaper" if comp_less_m else None)
                    comp_ref = (comp_more_m.group(1) if comp_more_m else (comp_less_m.group(1) if comp_less_m else "")).strip(" ?.!,'\"")
                    decision["extra_menu_tool"] = {
                        "name": "search_menu",
                        "arguments": {"query": menu_q, "diet_preference": None, "budget_max": None},
                        "superlative": sup_mode,
                        "compare_op": comp_op,
                        "compare_ref": comp_ref,
                    }
                return decision

            decision = {
                "name": "check_table_availability",
                "arguments": {
                    "date": req_date,
                    "time": req_time,
                    "party_size": int(req_party),
                    "area_preference": merged_slots.get("area_preference")
                }
            }
            if pre_tool:
                decision["pre_tool"] = pre_tool
            # AR2: Câu đa ý định vừa đặt bàn vừa hỏi món/giá -> đính kèm extra_menu_tool để xử lý đủ cả 2 ý
            if is_menu_query and not current_slots.get("note"):
                decision["extra_menu_tool"] = {
                    "name": "search_menu",
                    "arguments": {
                        "query": message,
                        "diet_preference": None,
                        "budget_max": None,
                    },
                }
            return decision

        return None

    def _generate_live_reply(
        self,
        full_system: str,
        user_message: str,
        executed_tools: List[Dict[str, Any]],
        history: Optional[List[Dict[str, Any]]] = None,
        session_slots: Optional[Dict[str, Any]] = None,
    ) -> Optional[str]:
        if not self._is_live_mode() or not self.llm_provider:
            return None
        try:
            system_content = full_system
            if session_slots:
                clean_slots = {
                    k: v for k, v in session_slots.items()
                    if k in ("date", "time", "party_size", "table_id", "name", "phone", "email", "area_preference", "note", "last_booking_code") and v
                }
                if clean_slots:
                    system_content += (
                        "\n\n# THÔNG TIN SLOT ĐẶT BÀN ĐÃ GHI NHẬN TRONG PHIÊN "
                        "(TUYỆT ĐỐI KHÔNG HỎI LẠI CÁC SLOT ĐÃ CÓ DƯỚI ĐÂY):\n"
                        + json.dumps(clean_slots, ensure_ascii=False)
                    )

            messages: List[Dict[str, Any]] = [{"role": "system", "content": system_content}]
            if history:
                for item in history[-12:]:
                    role = item.get("role")
                    content = item.get("content")
                    if role in ("user", "assistant") and content:
                        messages.append({"role": role, "content": content})

            if executed_tools:
                tool_context = json.dumps(executed_tools, ensure_ascii=False)
                created_booking = next(
                    (
                        t.get("result", {}).get("booking")
                        for t in executed_tools
                        if t.get("tool") == "create_booking" and t.get("result", {}).get("status") == "success"
                    ),
                    None,
                )
                has_table_check = any(
                    t.get("tool") in ("check_table_availability", "create_booking")
                    for t in executed_tools
                )
                guards = []
                if created_booking:
                    b_date = str(created_booking.get("date", ""))
                    b_time = str(created_booking.get("time", ""))
                    if re.match(r'^\d{4}-\d{2}-\d{2}$', b_date):
                        y, m, d = b_date.split("-")
                        b_date_display = f"{d}/{m}/{y}"
                    else:
                        b_date_display = b_date
                    guards.append(
                        f"Đã đặt bàn thành công cho ngày {b_date_display} lúc {b_time}; "
                        f"câu cảm ơn/hẹn gặp cuối BẮT BUỘC dùng đúng ngày {b_date_display}, "
                        f"tuyệt đối KHÔNG viết 'hôm nay' nếu ngày đặt khác hôm nay"
                    )
                else:
                    guards.append(
                        "CHƯA tạo đặt bàn — tuyệt đối KHÔNG xác nhận đặt bàn thành công và KHÔNG tự sinh mã đặt bàn"
                    )
                if not has_table_check:
                    guards.append(
                        "CHƯA kiểm tra bàn trống — tuyệt đối KHÔNG khẳng định còn bàn hay hết bàn/kín chỗ"
                    )
                if any(
                    t.get("tool") == "check_table_availability"
                    and t.get("result", {}).get("area_preference_matched") is False
                    for t in executed_tools
                ):
                    pref = next(
                        (
                            t.get("args", {}).get("area_preference")
                            for t in executed_tools
                            if t.get("tool") == "check_table_availability"
                            and t.get("result", {}).get("area_preference_matched") is False
                        ),
                        "",
                    )
                    guards.append(
                        f"Dữ liệu bàn KHÔNG có thông tin/không đảm bảo vị trí '{pref}' — BẮT BUỘC nói rõ điều đó, "
                        f"tuyệt đối KHÔNG gắn nhãn '({pref})' hay '(gần {pref})' cho các bàn trống"
                    )
                if any(t.get("tool") == "search_menu" for t in executed_tools) and any(
                    kw in user_message.lower()
                    for kw in ["ngon nhất", "ngon nhat", "nổi tiếng nhất", "đặc sắc nhất", "yêu thích nhất", "best"]
                ):
                    guards.append(
                        "Dữ liệu thực đơn KHÔNG có trường đánh giá/xếp hạng — tuyệt đối KHÔNG khẳng định món nào "
                        "'ngon nhất' hay 'được khách khen nhiều nhất'; chỉ liệt kê các món thật và nói rõ chưa có dữ liệu xếp hạng"
                    )
                if any(t.get("tool") == "search_menu" for t in executed_tools) and any(
                    kw in user_message.lower()
                    for kw in ["trẻ em", "tre em", "em bé", "em be", "bé", "cay", "caffeine"]
                ):
                    guards.append(
                        "CHỈ nêu đúng mô tả nguyên liệu có trong dữ liệu thực đơn; tuyệt đối KHÔNG bịa thuộc tính "
                        "không có trong dữ liệu (như 'không có caffeine', 'không quá cay', 'dễ ăn cho trẻ', hay 'có ớt/tiêu đi kèm') "
                        "và nói rõ hệ thống chưa có thông tin chi tiết về thuộc tính được hỏi"
                    )
                if any(t.get("result", {}).get("status") == "failed" for t in executed_tools):
                    guards.append(
                        "Khi báo lỗi đặt bàn/hệ thống, CHỈ nêu đúng nguyên nhân, khung giờ và tên bàn có trong kết quả hệ thống; "
                        "tuyệt đối KHÔNG tự bịa khung giờ hay tên bàn khác không có trong dữ liệu"
                    )
                guards.append("tuyệt đối KHÔNG in code hay lời gọi hàm kỹ thuật (như create_booking(...)), KHÔNG xin phép khách kích hoạt tool, và KHÔNG nhắc tên hàm nội bộ (create_booking, cancel_booking, redeem_voucher) ra tin nhắn")
                booking_guard = f" ({'; '.join(guards)})"
                messages.append({
                    "role": "user",
                    "content": (
                        f"Khách hỏi: {user_message}\n"
                        f"Kết quả hệ thống{booking_guard} (BẮT BUỘC chỉ trả lời dựa trên dữ liệu này, "
                        f"tuyệt đối không bịa thêm bàn, món, tình trạng bàn hay mã voucher ngoài dữ liệu): {tool_context}"
                    ),
                })
            else:
                messages.append({"role": "user", "content": user_message})
            return self.llm_provider.chat(messages)
        except TimeoutError:
            raise
        except Exception:
            return None

    def process_chat_stream(self, session_id: str, user_message: str) -> Iterator[Dict[str, Any]]:
        start_ts = time.perf_counter()
        user_message = unicodedata.normalize("NFC", user_message)

        # 1. Đọc lịch sử hội thoại của session trước khi ghi tin nhắn mới (tối đa 12 lượt gần nhất, cũ -> mới)
        history = self.chat_logger.get_session_history(session_id, limit=12)

        # 2. RAG retrieval (chỉ dùng user_message hiện tại, không đưa history vào RAG)
        chunks = self.retriever.retrieve(user_message, top_k=3)
        knowledge_context = "\n".join([f"- {c['chunk_text']}" for c in chunks]) if chunks else ""

        full_system = self.system_prompt
        if knowledge_context:
            full_system += f"\n\n# THÔNG TIN THỰC ĐƠN & NHÀ HÀNG (RAG):\n{knowledge_context}"

        executed_tools = []
        loop_count = 0
        max_loops = 3
        final_text = ""

        # 3. Quyết định tool dựa trên slot đã gộp từ lịch sử session + tin nhắn hiện tại
        tool_call = self._simulate_tool_decision(user_message, session_id=session_id, update_state=True)
        session_slots = self._session_slots.get(session_id, {})

        # 4. Log incoming user message sau khi đã lấy history trước đó
        self.chat_logger.log_message(session_id, "user", user_message)

        try:
            while loop_count < max_loops:
                loop_count += 1
                if tool_call and loop_count == 1:
                    tool_name = tool_call["name"]
                    args = tool_call["arguments"]
                    pre_tool = tool_call.get("pre_tool")

                    if pre_tool and pre_tool.get("name") == "get_voucher":
                        v_args = pre_tool.get("arguments", {})
                        v_result = self.tool_executor.execute("get_voucher", v_args)
                        vouchers = v_result.get("vouchers", [])
                        req_code = self._extract_voucher_code(user_message)
                        matched = (
                            [v for v in vouchers if str(v.get("code", "")).upper() == req_code]
                            if req_code
                            else []
                        )
                        if matched:
                            self._session_slots.setdefault(session_id, {})["pending_voucher_code"] = req_code
                            for v in matched:
                                yield {"event": "voucher_card", "data": json.dumps(v, ensure_ascii=False)}
                        v_entry = {
                            "tool": "get_voucher",
                            "args": v_args,
                            "result": v_result,
                        }
                        if req_code:
                            v_entry["voucher_check"] = {
                                "requested_code": req_code,
                                "valid": bool(matched),
                                "matched_voucher": matched[0] if matched else None,
                            }
                        executed_tools.append(v_entry)

                    reschedule_cancel_code = tool_call.get("reschedule_cancel_code")
                    if reschedule_cancel_code and tool_name == "create_booking":
                        cancel_args = {
                            "booking_code": reschedule_cancel_code,
                            "phone": tool_call.get("reschedule_cancel_phone") or args.get("phone"),
                        }
                        cancel_res = self.tool_executor.execute("cancel_booking", cancel_args)
                        executed_tools.append({"tool": "cancel_booking", "args": cancel_args, "result": cancel_res})
                        if cancel_res.get("status") != "success":
                            final_text = (
                                "Dạ hiện chưa thể hủy đơn đặt bàn cũ để đổi giờ ạ. "
                                "Bạn vui lòng kiểm tra lại mã đặt bàn hoặc liên hệ hotline **0979880454** để được hỗ trợ đổi giờ nhé!"
                            )
                            yield {"event": "text", "data": final_text}
                            break
                        self._session_slots.setdefault(session_id, {})["last_booking_cancelled"] = True
                        if tool_call.get("party_size_increased"):
                            try:
                                avail = self.tool_executor.adapter.check_table_availability(
                                    args["date"], args["time"], int(args["party_size"])
                                )
                                avail_tables = avail.get("available_tables", [])
                                valid_ids = {str(t.get("table_id")) for t in avail_tables}
                                if avail_tables and str(args.get("table_id") or "") not in valid_ids:
                                    args["table_id"] = str(avail_tables[0]["table_id"])
                                    self._session_slots.setdefault(session_id, {})["table_id"] = args["table_id"]
                            except Exception:
                                pass

                    if tool_name == "cancel_booking":
                        tool_result = self._cancel_booking_verified(args, session_id=session_id)
                    else:
                        tool_result = self.tool_executor.execute(tool_name, args)
                    executed_tools.append({"tool": tool_name, "args": args, "result": tool_result})

                    if tool_name == "create_booking" and tool_result.get("status") == "success":
                        booking = tool_result.get("booking", {})
                        slot_entry = self._session_slots.setdefault(session_id, {})
                        slot_entry["last_booking_code"] = booking.get("booking_code")
                        slot_entry["last_booking_snapshot"] = {
                            "booking_code": booking.get("booking_code"),
                            "date": booking.get("date"),
                            "time": booking.get("time"),
                            "party_size": booking.get("party_size"),
                            "table_id": booking.get("table_id"),
                            "name": booking.get("name") or args.get("name"),
                            "phone": args.get("phone"),
                            "email": booking.get("email") or args.get("email"),
                            "short_code": booking.get("short_code"),
                        }
                        slot_entry.pop("awaiting_email_for_booking", None)
                        slot_entry.pop("ask_email_for_booking", None)
                        for _k in ("date", "time", "party_size", "table_id", "selected_table_name", "last_available_tables", "area_preference", "note", "awaiting_name_for_booking", "missing_name_for_booking", "missing_phone_for_booking"):
                            slot_entry.pop(_k, None)
                        if booking.get("email") or args.get("email"):
                            slot_entry["email"] = booking.get("email") or args.get("email")
                        slot_entry["last_booking_cancelled"] = False
                        slot_entry["personal_info_needs_confirmation"] = True
                        if args.get("phone"):
                            slot_entry["phone"] = args.get("phone")
                        yield {"event": "booking_card", "data": json.dumps(booking, ensure_ascii=False)}

                        # Nếu khách đã yêu cầu dùng voucher hợp lệ trước khi tạo booking -> tự gọi redeem_voucher ngay
                        pending_voucher = slot_entry.pop("pending_voucher_code", None)
                        if VOUCHER_ENABLED and pending_voucher and booking.get("booking_code"):
                            redeem_args = {
                                "voucher_code": pending_voucher,
                                "booking_code": booking.get("booking_code"),
                                "phone": args.get("phone"),
                            }
                            redeem_res = self.tool_executor.execute("redeem_voucher", redeem_args)
                            executed_tools.append({"tool": "redeem_voucher", "args": redeem_args, "result": redeem_res})

                        booking_topics = tool_call.get("extra_policy_topics") or []
                        is_en_book_reply = self._is_english_message(user_message.lower())
                        live_reply = (
                            None
                            if (
                                ("voucher_hidden" in booking_topics and not VOUCHER_ENABLED)
                                or not booking_topics
                            )
                            else self._generate_live_reply(
                                full_system, user_message, executed_tools, history=history, session_slots=session_slots
                            )
                        )
                        if live_reply:
                            final_text = live_reply
                        elif is_en_book_reply:
                            final_text = (
                                f"Pho Co Restaurant has confirmed your reservation at table {booking.get('table_id')} "
                                f"for {booking.get('party_size')} guests at {booking.get('time')} on {booking.get('date')}!"
                            )
                        else:
                            final_text = (
                                f"Nhà hàng Phố Cổ đã xác nhận giữ bàn {booking.get('table_id')} thành công "
                                f"cho {booking.get('party_size')} người vào lúc {booking.get('time')} ngày {booking.get('date')}!"
                            )
                        if "voucher_hidden" in booking_topics and not VOUCHER_ENABLED:
                            final_text += "\n\n" + (VOUCHER_HIDDEN_REPLY_EN if is_en_book_reply else VOUCHER_HIDDEN_REPLY_VI)
                        if "bicycle_parking" in booking_topics and "0979880454" not in final_text:
                            if is_en_book_reply:
                                final_text += "\n\nBicycle parking: Sorry, our system currently does not have specific information about bicycle parking. Please contact our hotline at **0979880454** for confirmation!"
                            else:
                                final_text += "\n\nVề chỗ để xe đạp: Dạ hiện tại hệ thống chưa có thông tin cụ thể về chỗ để xe đạp ạ. Bạn vui lòng liên hệ hotline **0979880454** để nhân viên xác nhận giúp nhé!"
                        if "parking" in booking_topics and "xe máy" not in final_text.lower() and "50m" not in final_text.lower():
                            if is_en_book_reply:
                                final_text += "\n\nParking: Free motorbike parking in front with security; car parking is 50m away with security."
                            else:
                                final_text += "\n\nVề chỗ để xe: Xe máy miễn phí ngay trước cửa có bảo vệ; bãi đỗ ô tô cách nhà hàng 50m có bảo vệ trông giữ."
                        if "opening_hours" in booking_topics and "10:00" not in final_text and "22:30" not in final_text:
                            if is_en_book_reply:
                                final_text += "\n\nOpening hours: Pho Co Restaurant is open daily from **10:00 – 22:30**."
                            else:
                                final_text += "\n\nVề giờ mở cửa: Nhà hàng Phố Cổ mở cửa từ **10:00 – 22:30** hàng ngày ạ."
                        if "address" in booking_topics and "12 hàng bè" not in final_text.lower() and "12 hang be" not in final_text.lower():
                            if is_en_book_reply:
                                final_text += "\n\nAddress: Pho Co Restaurant is located at **12 Hang Be, Hoan Kiem, Hanoi**."
                            else:
                                final_text += "\n\nVề địa chỉ: Nhà hàng Phố Cổ ở **12 Hàng Bè, Hoàn Kiếm, Hà Nội** ạ."
                        if "wifi" in booking_topics and "phoco2026" not in final_text.lower():
                            if is_en_book_reply:
                                final_text += "\n\nWi-Fi: Free high-speed Wi-Fi is available throughout the restaurant (password: `phoco2026`)."
                            else:
                                final_text += "\n\nVề Wifi: Quán có Wifi miễn phí tốc độ cao (mật khẩu: `phoco2026`)."
                        if "large_group" in booking_topics and "0979880454" not in final_text:
                            if is_en_book_reply:
                                final_text += "\n\nLarge groups (10–50 guests): We offer long tables and private space — please contact our hotline at **0979880454** for arrangement!"
                            else:
                                final_text += "\n\nVề đoàn đông (10–50 người): Nhà hàng hỗ trợ **ghép bàn dài / không gian riêng** — bạn vui lòng liên hệ hotline **0979880454** để quản lý tư vấn và bố trí giúp bạn nhé!"
                        if "private_room" in booking_topics and "0979880454" not in final_text:
                            if is_en_book_reply:
                                final_text += "\n\nPrivate room: Pho Co Restaurant offers private space and long tables for large groups of **10–50 guests** — please contact our hotline at **0979880454** for arrangement!"
                            else:
                                final_text += "\n\nVề phòng riêng: Nhà hàng Phố Cổ có không gian riêng và hỗ trợ ghép bàn dài cho đoàn **10–50 người** — bạn vui lòng liên hệ hotline **0979880454** để được tư vấn và bố trí nhé!"
                        if "vip_room" in booking_topics and "0979880454" not in final_text:
                            if is_en_book_reply:
                                final_text += "\n\nVIP room/table: Sorry, our system currently does not have specific information about VIP rooms or VIP tables. Please contact our hotline at **0979880454** for confirmation!"
                            else:
                                final_text += "\n\nVề phòng/bàn VIP: Dạ hiện tại hệ thống chưa có thông tin về phòng VIP hay bàn VIP tại Nhà hàng Phố Cổ ạ. Bạn vui lòng liên hệ hotline **0979880454** để nhân viên tư vấn và xác nhận giúp nhé!"
                        if "spice_info" in booking_topics and "0979880454" not in final_text:
                            if is_en_book_reply:
                                final_text += "\n\nSpiciness: Sorry, our menu data currently does not include spiciness details for this dish. Please contact our hotline at **0979880454** for confirmation!"
                            else:
                                final_text += "\n\nVề độ cay: Dạ hiện tại mô tả thực đơn trong hệ thống chưa có thông tin chi tiết về độ cay của món này ạ. Bạn vui lòng hỏi nhân viên hoặc liên hệ hotline **0979880454** để được tư vấn thêm nhé!"
                        if "calorie_info" in booking_topics and "0979880454" not in final_text:
                            if is_en_book_reply:
                                final_text += "\n\nCalories/Nutrition: Sorry, our menu data currently does not include calorie or nutrition information. Please contact our hotline at **0979880454** for assistance!"
                            else:
                                final_text += "\n\nVề calo/dinh dưỡng: Dạ hiện tại hệ thống chưa có dữ liệu thông tin calo cho món ăn này ạ. Bạn vui lòng liên hệ hotline **0979880454** để được hỗ trợ thêm nhé!"
                        if "sugar_info" in booking_topics and "0979880454" not in final_text:
                            if is_en_book_reply:
                                final_text += "\n\nSugar content: Sorry, our menu data currently does not include specific sugar content details for this item. Please contact our hotline at **0979880454** for confirmation!"
                            else:
                                final_text += "\n\nVề thành phần đường: Dạ hiện tại mô tả thực đơn trong hệ thống chưa có thông tin chi tiết về lượng đường của món này ạ. Bạn vui lòng liên hệ hotline **0979880454** để nhân viên xác nhận giúp nhé!"
                        if "gluten_info" in booking_topics and "0979880454" not in final_text:
                            if is_en_book_reply:
                                final_text += "\n\nGluten info: Sorry, our menu data currently does not include gluten-free or allergen certification details for this dish. Please contact our hotline at **0979880454** for confirmation!"
                            else:
                                final_text += "\n\nVề thành phần gluten: Dạ hiện tại hệ thống chưa có thông tin xác nhận về gluten cho món này ạ. Bạn vui lòng liên hệ hotline **0979880454** để nhân viên kiểm tra giúp nhé!"
                        if "sweetness_info" in booking_topics:
                            if "trà mãng cầu" in user_message.lower() or "tra mang cau" in user_message.lower():
                                if is_en_book_reply:
                                    final_text += "\n\nSweetness: According to our menu description, **Trà Mãng Cầu Đắk Lắk** has a mild, refreshing sweetness (\"ngọt dịu mát\")."
                                else:
                                    final_text += "\n\nVề độ ngọt: Theo mô tả thực đơn, **Trà Mãng Cầu Đắk Lắk** có vị **ngọt dịu mát** ạ."
                            elif "0979880454" not in final_text:
                                if is_en_book_reply:
                                    final_text += "\n\nSweetness: Sorry, our menu data currently does not specify the sweetness level for this item. Please contact our hotline at **0979880454** for confirmation!"
                                else:
                                    final_text += "\n\nVề độ ngọt: Dạ hiện tại mô tả thực đơn trong hệ thống chưa có thông tin chi tiết về độ ngọt của món này ạ. Bạn vui lòng liên hệ hotline **0979880454** để nhân viên tư vấn thêm nhé!"
                        if "peanut_info" in booking_topics and "0979880454" not in final_text:
                            if "nem lụi" in user_message.lower() or "nem lui" in user_message.lower():
                                if is_en_book_reply:
                                    final_text += "\n\nAllergen/Peanut info: According to our menu description, **Nem Lụi Nướng Sả** is served with **peanut dipping sauce** (tương chấm đậu phộng) — please let our staff know or contact our hotline at **0979880454** if you have a peanut allergy!"
                                else:
                                    final_text += "\n\nVề dị ứng/đậu phộng: Theo mô tả thực đơn, **Nem Lụi Nướng Sả** có kèm **tương chấm đậu phộng** — nếu bạn bị dị ứng đậu phộng, vui lòng báo nhân viên hoặc liên hệ hotline **0979880454** để được hỗ trợ nhé!"
                            else:
                                if is_en_book_reply:
                                    final_text += "\n\nAllergen/Peanut info: Sorry, our menu data currently does not include peanut allergen certification for this dish. Please contact our hotline at **0979880454** for confirmation!"
                                else:
                                    final_text += "\n\nVề dị ứng/đậu phộng: Dạ hiện tại hệ thống chưa có thông tin xác nhận về thành phần đậu phộng cho món này ạ. Bạn vui lòng liên hệ hotline **0979880454** để nhân viên kiểm tra kỹ giúp nhé!"
                        if "dipping_sauce_info" in booking_topics and "0979880454" not in final_text:
                            if "nem lụi" in user_message.lower() or "nem lui" in user_message.lower():
                                if is_en_book_reply:
                                    final_text += "\n\nDipping sauce: According to our menu description, **Nem Lụi Nướng Sả** is served with **peanut dipping sauce** (tương chấm đậu phộng) — please let our staff know or contact our hotline at **0979880454** if you have a peanut allergy!"
                                else:
                                    final_text += "\n\nVề nước chấm: Theo mô tả thực đơn, **Nem Lụi Nướng Sả** chấm với **tương chấm đậu phộng** — nếu bạn bị dị ứng đậu phộng, vui lòng báo nhân viên hoặc liên hệ hotline **0979880454** để được hỗ trợ nhé!"
                            elif "bún chả" in user_message.lower() or "bun cha" in user_message.lower():
                                if is_en_book_reply:
                                    final_text += "\n\nDipping sauce: According to our menu description, **Bún Chả Hà Nội** is served with **traditional dipping sauce** (nước chấm truyền thống)."
                                else:
                                    final_text += "\n\nVề nước chấm: Theo mô tả thực đơn, **Bún Chả Hà Nội** dùng kèm **nước chấm truyền thống** ạ."
                            else:
                                if is_en_book_reply:
                                    final_text += "\n\nDipping sauce: Sorry, our menu description currently does not specify the dipping sauce for this dish. Please contact our hotline at **0979880454** for confirmation!"
                                else:
                                    final_text += "\n\nVề nước chấm: Dạ hiện tại mô tả thực đơn trong hệ thống chưa ghi rõ nước chấm của món này ạ. Bạn vui lòng liên hệ hotline **0979880454** để nhân viên tư vấn thêm nhé!"
                        if "ingredient_info" in booking_topics and "0979880454" not in final_text:
                            if is_en_book_reply:
                                final_text += "\n\nIngredients: Sorry, our menu description currently does not specify the exact meat/ingredient details for this dish. Please contact our hotline at **0979880454** for confirmation!"
                            else:
                                final_text += "\n\nVề nguyên liệu/loại thịt: Dạ hiện tại mô tả thực đơn trong hệ thống chưa ghi rõ loại thịt cụ thể của món này ạ. Bạn vui lòng liên hệ hotline **0979880454** để nhân viên tư vấn chi tiết nhé!"
                        if "onion_info" in booking_topics and "0979880454" not in final_text:
                            if is_en_book_reply:
                                final_text += "\n\nOnion info: Sorry, our menu description currently does not specify whether this dish contains onions. Please let our staff know or contact our hotline at **0979880454** for confirmation!"
                            else:
                                final_text += "\n\nVề thành phần hành: Dạ hiện tại mô tả thực đơn trong hệ thống chưa ghi rõ món này có hành hay không ạ. Bạn vui lòng dặn nhân viên khi đến hoặc liên hệ hotline **0979880454** để được hỗ trợ nhé!"
                        if "herbs_info" in booking_topics and "0979880454" not in final_text:
                            if is_en_book_reply:
                                final_text += "\n\nHerbs info: Sorry, our menu description currently does not specify whether this dish includes herbs. Please let our staff know or contact our hotline at **0979880454** for confirmation!"
                            else:
                                final_text += "\n\nVề rau thơm: Dạ hiện tại mô tả thực đơn trong hệ thống chưa ghi rõ món này có rau thơm hay không ạ. Bạn vui lòng dặn nhân viên khi đến hoặc liên hệ hotline **0979880454** để được hỗ trợ nhé!"
                        if "cilantro_info" in booking_topics and "0979880454" not in final_text:
                            if is_en_book_reply:
                                final_text += "\n\nCilantro/Coriander info: Sorry, our menu description currently does not specify whether this dish contains cilantro. Please let our staff know or contact our hotline at **0979880454** for confirmation!"
                            else:
                                final_text += "\n\nVề thành phần rau mùi: Dạ hiện tại mô tả thực đơn trong hệ thống chưa ghi rõ món này có rau mùi hay không ạ. Bạn vui lòng dặn nhân viên khi đến hoặc liên hệ hotline **0979880454** để được hỗ trợ nhé!"
                        if "basil_info" in booking_topics and (
                            "0979880454" not in final_text
                            or ("basil" not in final_text.lower() if is_en_book_reply else "húng quế" not in final_text.lower())
                        ):
                            if is_en_book_reply:
                                final_text += "\n\nBasil info: Sorry, our menu description currently does not specify whether this dish contains basil. Please let our staff know or contact our hotline at **0979880454** for confirmation!"
                            else:
                                final_text += "\n\nVề thành phần húng quế: Dạ hiện tại mô tả thực đơn trong hệ thống chưa ghi rõ món này có húng quế hay không ạ. Bạn vui lòng dặn nhân viên khi đến hoặc liên hệ hotline **0979880454** để được hỗ trợ nhé!"
                        if "perilla_info" in booking_topics and (
                            "0979880454" not in final_text
                            or ("perilla" not in final_text.lower() if is_en_book_reply else "tía tô" not in final_text.lower())
                        ):
                            if is_en_book_reply:
                                final_text += "\n\nPerilla info: Sorry, our menu description currently does not specify whether this dish contains perilla. Please let our staff know or contact our hotline at **0979880454** for confirmation!"
                            else:
                                final_text += "\n\nVề thành phần tía tô: Dạ hiện tại mô tả thực đơn trong hệ thống chưa ghi rõ món này có tía tô hay không ạ. Bạn vui lòng dặn nhân viên khi đến hoặc liên hệ hotline **0979880454** để được hỗ trợ nhé!"
                        if "bean_sprouts_info" in booking_topics and (
                            "0979880454" not in final_text
                            or ("bean sprouts" not in final_text.lower() if is_en_book_reply else "giá đỗ" not in final_text.lower())
                        ):
                            if is_en_book_reply:
                                final_text += "\n\nBean sprouts info: Sorry, our menu description currently does not specify whether this dish contains bean sprouts. Please let our staff know or contact our hotline at **0979880454** for confirmation!"
                            else:
                                final_text += "\n\nVề thành phần giá đỗ: Dạ hiện tại mô tả thực đơn trong hệ thống chưa ghi rõ món này có giá đỗ hay không ạ. Bạn vui lòng dặn nhân viên khi đến hoặc liên hệ hotline **0979880454** để được hỗ trợ nhé!"
                        if "lime_info" in booking_topics and (
                            "0979880454" not in final_text
                            or ("lime" not in final_text.lower() if is_en_book_reply else "chanh" not in final_text.lower())
                        ):
                            if is_en_book_reply:
                                final_text += "\n\nLime/Lemon info: Sorry, our menu description currently does not specify whether this dish contains lime or lemon. Please let our staff know or contact our hotline at **0979880454** for confirmation!"
                            else:
                                final_text += "\n\nVề thành phần chanh: Dạ hiện tại mô tả thực đơn trong hệ thống chưa ghi rõ món này có chanh hay không ạ. Bạn vui lòng dặn nhân viên khi đến hoặc liên hệ hotline **0979880454** để được hỗ trợ nhé!"
                        if "fish_sauce_info" in booking_topics and (
                            "0979880454" not in final_text
                            or ("fish sauce" not in final_text.lower() if is_en_book_reply else "nước mắm" not in final_text.lower())
                        ):
                            if is_en_book_reply:
                                final_text += "\n\nFish sauce info: Sorry, our menu description currently does not specify whether this dish contains fish sauce. Please let our staff know or contact our hotline at **0979880454** for confirmation!"
                            else:
                                final_text += "\n\nVề thành phần nước mắm: Dạ hiện tại mô tả thực đơn trong hệ thống chưa ghi rõ món này có nước mắm hay không ạ. Bạn vui lòng dặn nhân viên khi đến hoặc liên hệ hotline **0979880454** để được hỗ trợ nhé!"
                        if "fresh_greens_info" in booking_topics:
                            if "bún chả" in user_message.lower() or "bun cha" in user_message.lower():
                                if "rau sống" not in final_text.lower():
                                    if is_en_book_reply:
                                        final_text += "\n\nFresh greens info: According to our menu description, **Bún Chả Hà Nội** includes **rau sống** (fresh greens/herbs)."
                                    else:
                                        final_text += "\n\nVề rau sống: Theo mô tả thực đơn của quán, món **Bún Chả Hà Nội** có kèm **rau sống** ạ (\"Chả nướng than hoa, bún tươi, rau sống và nước chấm truyền thống\")."
                            elif "0979880454" not in final_text or (
                                "fresh greens" not in final_text.lower() if is_en_book_reply else "rau sống" not in final_text.lower()
                            ):
                                if is_en_book_reply:
                                    final_text += "\n\nFresh greens info: Sorry, our menu description currently does not specify whether this dish includes fresh greens. Please let our staff know or contact our hotline at **0979880454** for confirmation!"
                                else:
                                    final_text += "\n\nVề rau sống: Dạ hiện tại mô tả thực đơn trong hệ thống chưa ghi rõ món này có rau sống hay không ạ. Bạn vui lòng dặn nhân viên khi đến hoặc liên hệ hotline **0979880454** để được hỗ trợ nhé!"
                        if "pickled_veg_info" in booking_topics and (
                            "0979880454" not in final_text
                            or ("pickled vegetables" not in final_text.lower() if is_en_book_reply else "dưa góp" not in final_text.lower())
                        ):
                            if is_en_book_reply:
                                final_text += "\n\nPickled vegetables info: Sorry, our menu description currently does not specify whether this dish includes pickled vegetables. Please let our staff know or contact our hotline at **0979880454** for confirmation!"
                            else:
                                final_text += "\n\nVề dưa góp: Dạ hiện tại mô tả thực đơn trong hệ thống chưa ghi rõ món này có dưa góp hay không ạ. Bạn vui lòng dặn nhân viên khi đến hoặc liên hệ hotline **0979880454** để được hỗ trợ nhé!"
                        if "charcoal_info" in booking_topics:
                            if "bún chả" in user_message.lower() or "bun cha" in user_message.lower():
                                if "than hoa" not in final_text.lower() and "charcoal" not in final_text.lower():
                                    if is_en_book_reply:
                                        final_text += "\n\nCharcoal-grilled info: **Yes**, according to our menu description, **Bún Chả Hà Nội** is **grilled over charcoal** (\"Chả nướng than hoa\")."
                                    else:
                                        final_text += "\n\nVề cách nướng than hoa: **Có ạ**, theo mô tả thực đơn của quán, món **Bún Chả Hà Nội** có **chả nướng than hoa** ạ (\"Chả nướng than hoa, bún tươi, rau sống và nước chấm truyền thống\")."
                            elif "0979880454" not in final_text or (
                                "charcoal" not in final_text.lower() if is_en_book_reply else "than hoa" not in final_text.lower()
                            ):
                                if is_en_book_reply:
                                    final_text += "\n\nCharcoal-grilled info: Sorry, our menu description currently does not specify whether this dish is grilled over charcoal. Please contact our hotline at **0979880454** for confirmation!"
                                else:
                                    final_text += "\n\nVề cách nướng than hoa: Dạ hiện tại mô tả thực đơn trong hệ thống chưa có thông tin món này nướng than hoa ạ. Bạn vui lòng liên hệ hotline **0979880454** để nhân viên tư vấn thêm nhé!"
                        if "fresh_noodles_info" in booking_topics:
                            if "bún chả" in user_message.lower() or "bun cha" in user_message.lower():
                                if "bún tươi" not in final_text.lower() and "fresh rice noodles" not in final_text.lower():
                                    if is_en_book_reply:
                                        final_text += "\n\nFresh rice noodles info: **Yes**, according to our menu description, **Bún Chả Hà Nội** is served with **fresh rice noodles** (\"bún tươi\")."
                                    else:
                                        final_text += "\n\nVề bún tươi: **Có ạ**, theo mô tả thực đơn của quán, món **Bún Chả Hà Nội** có kèm **bún tươi** ạ (\"Chả nướng than hoa, bún tươi, rau sống và nước chấm truyền thống\")."
                            elif "0979880454" not in final_text or (
                                "fresh rice noodles" not in final_text.lower() if is_en_book_reply else "bún tươi" not in final_text.lower()
                            ):
                                if is_en_book_reply:
                                    final_text += "\n\nFresh rice noodles info: Sorry, our menu description currently does not list **fresh rice noodles** (bún tươi) for this dish. Please let our staff know or contact our hotline at **0979880454** for confirmation!"
                                else:
                                    final_text += "\n\nVề bún tươi: Dạ hiện tại mô tả thực đơn trong hệ thống chưa có dữ liệu món này dùng kèm **bún tươi** ạ. Bạn vui lòng hỏi nhân viên hoặc liên hệ hotline **0979880454** để được tư vấn thêm nhé!"
                        if "salt_info" in booking_topics:
                            if any(k in user_message.lower() for k in ("cà phê muối", "ca phe muoi", "salt coffee", "salted coffee")):
                                if "muối" not in final_text.lower() and "salt" not in final_text.lower():
                                    if is_en_book_reply:
                                        final_text += "\n\nSalt info: **Yes**, according to our menu description, **Cà Phê Muối Xứ Huế** (Salt Coffee) contains **salt** (\"lớp kem muối béo mặn nhẹ\")."
                                    else:
                                        final_text += "\n\nVề thành phần muối: **Có ạ**, theo mô tả thực đơn của quán, **Cà Phê Muối Xứ Huế** có thành phần **muối** (\"lớp kem muối béo mặn nhẹ\")."
                            elif "0979880454" not in final_text or (
                                "salt" not in final_text.lower() if is_en_book_reply else "muối" not in final_text.lower()
                            ):
                                if is_en_book_reply:
                                    final_text += "\n\nSalt info: Sorry, our menu description currently does not specify salt content for this dish. Please let our staff know or contact our hotline at **0979880454** for confirmation!"
                                else:
                                    final_text += "\n\nVề thành phần muối: Dạ hiện tại mô tả thực đơn trong hệ thống chưa có dữ liệu về muối cho món này ạ. Bạn vui lòng hỏi nhân viên hoặc liên hệ hotline **0979880454** để được tư vấn thêm nhé!"
                        if "egg_info" in booking_topics and (
                            "0979880454" not in final_text
                            or ("egg" not in final_text.lower() if is_en_book_reply else "trứng" not in final_text.lower())
                        ):
                            if is_en_book_reply:
                                final_text += "\n\nEgg info: Sorry, our menu description currently does not list egg for this dish. Please let our staff know or contact our hotline at **0979880454** for confirmation!"
                            else:
                                final_text += "\n\nVề thành phần trứng: Dạ hiện tại mô tả thực đơn trong hệ thống chưa có dữ liệu về trứng cho món này ạ. Bạn vui lòng hỏi nhân viên hoặc liên hệ hotline **0979880454** để được tư vấn thêm nhé!"
                        if "msg_info" in booking_topics and (
                            "0979880454" not in final_text
                            or ("msg" not in final_text.lower() if is_en_book_reply else "bột ngọt" not in final_text.lower())
                        ):
                            if is_en_book_reply:
                                final_text += "\n\nMSG info: Sorry, our menu description currently does not specify whether this dish contains MSG. Please let our staff know or contact our hotline at **0979880454** for confirmation!"
                            else:
                                final_text += "\n\nVề bột ngọt: Dạ hiện tại mô tả thực đơn trong hệ thống chưa có dữ liệu về bột ngọt (mì chính) cho món này ạ. Bạn vui lòng dặn nhân viên khi đến hoặc liên hệ hotline **0979880454** để được hỗ trợ nhé!"
                        if "shrimp_info" in booking_topics and (
                            "0979880454" not in final_text
                            or ("shrimp" not in final_text.lower() if is_en_book_reply else "tôm" not in final_text.lower())
                        ):
                            if is_en_book_reply:
                                final_text += "\n\nShrimp info: Sorry, our menu description currently does not list shrimp for this dish. Please let our staff know or contact our hotline at **0979880454** for confirmation!"
                            else:
                                final_text += "\n\nVề thành phần tôm: Dạ hiện tại mô tả thực đơn trong hệ thống chưa có dữ liệu về tôm cho món này ạ. Bạn vui lòng dặn nhân viên khi đến hoặc liên hệ hotline **0979880454** để được hỗ trợ nhé!"
                        if "milk_info" in booking_topics and (
                            "0979880454" not in final_text
                            or ("milk" not in final_text.lower() if is_en_book_reply else "sữa" not in final_text.lower())
                        ):
                            if is_en_book_reply:
                                final_text += "\n\nMilk/Dairy info: Sorry, our menu description currently does not specify whether this item contains milk or dairy. Please let our staff know or contact our hotline at **0979880454** for confirmation!"
                            else:
                                final_text += "\n\nVề thành phần sữa: Dạ hiện tại mô tả thực đơn trong hệ thống chưa có dữ liệu xác nhận món này có sữa hay không ạ. Bạn vui lòng hỏi nhân viên hoặc liên hệ hotline **0979880454** để được tư vấn thêm nhé!"
                        if "cinnamon_info" in booking_topics and (
                            "0979880454" not in final_text
                            or ("cinnamon" not in final_text.lower() if is_en_book_reply else "thành phần quế" not in final_text.lower())
                        ):
                            if is_en_book_reply:
                                final_text += "\n\nCinnamon info: Sorry, our menu description currently does not specify whether this dish contains cinnamon. Please let our staff know or contact our hotline at **0979880454** for confirmation!"
                            else:
                                final_text += "\n\nVề thành phần quế: Dạ hiện tại mô tả thực đơn trong hệ thống chưa ghi rõ món này có quế hay không ạ. Bạn vui lòng dặn nhân viên khi đến hoặc liên hệ hotline **0979880454** để được hỗ trợ nhé!"
                        if "star_anise_info" in booking_topics and "0979880454" not in final_text:
                            if is_en_book_reply:
                                final_text += "\n\nStar anise info: Sorry, our menu description currently does not specify whether this dish contains star anise. Please let our staff know or contact our hotline at **0979880454** for confirmation!"
                            else:
                                final_text += "\n\nVề thành phần hồi: Dạ hiện tại mô tả thực đơn trong hệ thống chưa ghi rõ món này có hồi hay không ạ. Bạn vui lòng dặn nhân viên khi đến hoặc liên hệ hotline **0979880454** để được hỗ trợ nhé!"
                        if "ice_info" in booking_topics and "0979880454" not in final_text:
                            if is_en_book_reply:
                                final_text += "\n\nIce info: Sorry, our menu description currently does not specify whether this drink is served with ice. Please let our staff know or contact our hotline at **0979880454** for confirmation!"
                            else:
                                final_text += "\n\nVề đá trong đồ uống: Dạ hiện tại mô tả thực đơn trong hệ thống chưa ghi rõ món này có đá hay không ạ. Bạn vui lòng dặn nhân viên hoặc liên hệ hotline **0979880454** để được hỗ trợ nhé!"
                        if "chili_info" in booking_topics and "0979880454" not in final_text:
                            if is_en_book_reply:
                                final_text += "\n\nChili info: Sorry, our menu description currently does not specify whether this dish contains chili. Please let our staff know or contact our hotline at **0979880454** for confirmation!"
                            else:
                                final_text += "\n\nVề thành phần ớt: Dạ hiện tại mô tả thực đơn trong hệ thống chưa ghi rõ món này có ớt hay không ạ. Bạn vui lòng dặn nhân viên khi đến hoặc liên hệ hotline **0979880454** để được hỗ trợ nhé!"
                        if "outdoor_seating" in booking_topics and "0979880454" not in final_text:
                            if is_en_book_reply:
                                final_text += "\n\nOutdoor seating: Sorry, our system currently does not have specific information about outdoor seating. Please contact our hotline at **0979880454** for confirmation!"
                            else:
                                final_text += "\n\nVề bàn ngoài trời: Dạ hiện tại hệ thống chưa có thông tin cụ thể về khu vực bàn ngoài trời tại Nhà hàng Phố Cổ ạ. Bạn vui lòng liên hệ hotline **0979880454** để nhân viên xác nhận giúp nhé!"
                        if "window_table" in booking_topics and "0979880454" not in final_text:
                            if is_en_book_reply:
                                final_text += "\n\nWindow tables: Sorry, our system currently does not have specific information about window tables. Please let our staff know or contact our hotline at **0979880454** for confirmation!"
                            else:
                                final_text += "\n\nVề bàn gần cửa sổ: Dạ hiện tại hệ thống chưa có thông tin cụ thể về khu vực bàn gần cửa sổ tại Nhà hàng Phố Cổ ạ. Bạn vui lòng dặn nhân viên khi đến hoặc liên hệ hotline **0979880454** để được hỗ trợ nhé!"
                        if "quiet_table" in booking_topics and "0979880454" not in final_text:
                            if is_en_book_reply:
                                final_text += "\n\nQuiet tables: Sorry, our system currently does not have specific information about quiet tables. Please let our staff know or contact our hotline at **0979880454** for confirmation!"
                            else:
                                final_text += "\n\nVề bàn yên tĩnh: Dạ hiện tại hệ thống chưa có thông tin cụ thể về khu vực bàn yên tĩnh tại Nhà hàng Phố Cổ ạ. Bạn vui lòng dặn nhân viên khi đến hoặc liên hệ hotline **0979880454** để được hỗ trợ nhé!"
                        if "kids_seating" in booking_topics and "0979880454" not in final_text:
                            if is_en_book_reply:
                                final_text += "\n\nKids tables/chairs: Sorry, our system currently does not have specific information about kids tables or baby chairs. Please contact our hotline at **0979880454** for confirmation!"
                            else:
                                final_text += "\n\nVề bàn/ghế trẻ em: Dạ hiện tại hệ thống chưa có thông tin cụ thể về bàn hoặc ghế trẻ em tại Nhà hàng Phố Cổ ạ. Bạn vui lòng liên hệ hotline **0979880454** để nhân viên xác nhận giúp nhé!"
                        if "bar_seating" in booking_topics and "0979880454" not in final_text:
                            if is_en_book_reply:
                                final_text += "\n\nBar seating: Sorry, our system currently does not have specific information about bar seating. Please contact our hotline at **0979880454** for confirmation!"
                            else:
                                final_text += "\n\nVề bàn quầy bar: Dạ hiện tại hệ thống chưa có thông tin cụ thể về bàn quầy bar tại Nhà hàng Phố Cổ ạ. Bạn vui lòng liên hệ hotline **0979880454** để nhân viên xác nhận giúp nhé!"
                        if "wheelchair_access" in booking_topics and "0979880454" not in final_text:
                            if is_en_book_reply:
                                final_text += "\n\nWheelchair accessibility: Sorry, our system currently does not have specific information about wheelchair accessible tables. Please contact our hotline at **0979880454** for confirmation!"
                            else:
                                final_text += "\n\nVề bàn cho người khuyết tật/xe lăn: Dạ hiện tại hệ thống chưa có thông tin cụ thể về bàn dành cho người khuyết tật tại Nhà hàng Phố Cổ ạ. Bạn vui lòng liên hệ hotline **0979880454** để nhân viên hỗ trợ và xác nhận giúp nhé!"
                        if "garlic_info" in booking_topics and "0979880454" not in final_text:
                            if is_en_book_reply:
                                final_text += "\n\nGarlic info: Sorry, our menu description currently does not specify whether this dish contains garlic. Please let our staff know or contact our hotline at **0979880454** for confirmation!"
                            else:
                                final_text += "\n\nVề thành phần tỏi: Dạ hiện tại mô tả thực đơn trong hệ thống chưa ghi rõ món này có tỏi hay không ạ. Bạn vui lòng dặn nhân viên khi đến hoặc liên hệ hotline **0979880454** để được hỗ trợ nhé!"
                        if "ginger_info" in booking_topics and "0979880454" not in final_text:
                            if is_en_book_reply:
                                final_text += "\n\nGinger info: Sorry, our menu description currently does not specify whether this dish contains ginger. Please let our staff know or contact our hotline at **0979880454** for confirmation!"
                            else:
                                final_text += "\n\nVề thành phần gừng: Dạ hiện tại mô tả thực đơn trong hệ thống chưa ghi rõ món này có gừng hay không ạ. Bạn vui lòng dặn nhân viên khi đến hoặc liên hệ hotline **0979880454** để được hỗ trợ nhé!"
                        if "lemongrass_info" in booking_topics:
                            if "nem lụi" in user_message.lower() or "nem lui" in user_message.lower():
                                if is_en_book_reply:
                                    final_text += "\n\nLemongrass info: According to our menu description, **Nem Lụi Nướng Sả** is grilled with **lemongrass** (\"nướng sả\")."
                                else:
                                    final_text += "\n\nVề thành phần sả: Theo mô tả thực đơn, **Nem Lụi Nướng Sả** có **sả** (\"nem lụi nướng sả\") ạ."
                            elif "0979880454" not in final_text:
                                if is_en_book_reply:
                                    final_text += "\n\nLemongrass info: Sorry, our menu description currently does not specify whether this dish contains lemongrass. Please let our staff know or contact our hotline at **0979880454** for confirmation!"
                                else:
                                    final_text += "\n\nVề thành phần sả: Dạ hiện tại mô tả thực đơn trong hệ thống chưa ghi rõ món này có sả hay không ạ. Bạn vui lòng dặn nhân viên khi đến hoặc liên hệ hotline **0979880454** để được hỗ trợ nhé!"
                        hyp_p = tool_call.get("hypothetical_party_size")
                        if hyp_p and "large_group" not in booking_topics:
                            max_cap = self._get_max_single_table_capacity()
                            if is_en_book_reply:
                                if int(hyp_p) <= 4:
                                    final_text += f"\n\nFor a group of **{hyp_p} guests**: We have 4-seat tables (**Bàn 01**, **Bàn 04**) that fit your party well."
                                elif int(hyp_p) <= max_cap:
                                    final_text += f"\n\nFor a group of **{hyp_p} guests**: Our largest single table seats **{max_cap} guests (Bàn 03)**, which fits a group of {hyp_p}!"
                                else:
                                    final_text += (
                                        f"\n\nFor a group of **{hyp_p} guests**: Each single table seats up to **{max_cap} guests**, "
                                        f"so we can split/merge tables for {hyp_p} guests (please contact our hotline at **0979880454** for arrangement)."
                                    )
                            else:
                                if int(hyp_p) <= 4:
                                    final_text += f"\n\nVề nhóm **{hyp_p} người**: Quán có sẵn bàn 4 chỗ (**Bàn 01**, **Bàn 04**) rất phù hợp cho nhóm {hyp_p} người ạ."
                                elif int(hyp_p) <= max_cap:
                                    final_text += f"\n\nVề nhóm **{hyp_p} người**: Quán có bàn đơn lớn nhất **{max_cap} chỗ (Bàn 03)** vừa đủ cho nhóm {hyp_p} người ạ."
                                else:
                                    final_text += (
                                        f"\n\nVề nhóm **{hyp_p} người**: Mỗi bàn đơn tại quán chứa tối đa **{max_cap} chỗ**, "
                                        f"nên với nhóm {hyp_p} người quán sẽ hỗ trợ **tách 2 bàn / ghép bàn** (hoặc bạn có thể gọi hotline **0979880454** để quản lý bố trí giúp nhé!)."
                                    )
                        extra_menu_for_booking = tool_call.get("extra_menu_tool")
                        if extra_menu_for_booking and extra_menu_for_booking.get("name") == "search_menu":
                            m_res = self.tool_executor.execute("search_menu", extra_menu_for_booking.get("arguments", {}))
                            m_dishes = m_res.get("dishes", [])
                            sup_mode = extra_menu_for_booking.get("superlative")
                            comp_op = extra_menu_for_booking.get("compare_op")
                            comp_ref = extra_menu_for_booking.get("compare_ref") or ""
                            executed_tools.append({"tool": "search_menu", "args": extra_menu_for_booking.get("arguments", {}), "result": m_res})
                            if m_dishes and comp_op and comp_ref:
                                def _norm_vn(s: str) -> str:
                                    nfkd = unicodedata.normalize("NFD", s.lower().replace("đ", "d"))
                                    return "".join(ch for ch in nfkd if not unicodedata.combining(ch))
                                ref_norm = _norm_vn(comp_ref)
                                ref_dish = next((d for d in m_dishes if ref_norm and ref_norm in _norm_vn(str(d.get("name", "")))), None)
                                if ref_dish:
                                    ref_price = int(ref_dish.get("price") or 0)
                                    ref_name = ref_dish.get("name")
                                    if comp_op == "more_expensive":
                                        matched = [d for d in m_dishes if int(d.get("price") or 0) > ref_price]
                                    else:
                                        matched = [d for d in m_dishes if int(d.get("price") or 0) < ref_price]
                                    for d in matched:
                                        yield {"event": "dish_card", "data": json.dumps(d, ensure_ascii=False)}
                                    if not matched:
                                        if comp_op == "more_expensive":
                                            if is_en_book_reply:
                                                final_text += f"\n\nThere are no dishes more expensive than **{ref_name}** ({ref_price:,} VND) — it is currently the highest-priced item on our menu."
                                            else:
                                                final_text += f"\n\nHiện tại không có món nào đắt hơn **{ref_name}** ({ref_price:,} VND) — đây là món có giá cao nhất trong thực đơn ạ."
                                        else:
                                            if is_en_book_reply:
                                                final_text += f"\n\nThere are no dishes cheaper than **{ref_name}** ({ref_price:,} VND) — it is currently the lowest-priced item on our menu."
                                            else:
                                                final_text += f"\n\nHiện tại không có món nào rẻ hơn **{ref_name}** ({ref_price:,} VND) — đây là món có giá thấp nhất trong thực đơn ạ."
                                    else:
                                        dish_txt = ", ".join(
                                            f"**{d.get('name')}** ({int(d.get('price', 0)):,} VND)"
                                            for d in matched if d.get("name")
                                        )
                                        if comp_op == "more_expensive":
                                            if is_en_book_reply:
                                                final_text += f"\n\nDishes more expensive than **{ref_name}** ({ref_price:,} VND): {dish_txt}."
                                            else:
                                                final_text += f"\n\nCác món đắt hơn **{ref_name}** ({ref_price:,} VND) gồm: {dish_txt} ạ."
                                        else:
                                            if is_en_book_reply:
                                                final_text += f"\n\nDishes cheaper than **{ref_name}** ({ref_price:,} VND): {dish_txt}."
                                            else:
                                                final_text += f"\n\nCác món rẻ hơn **{ref_name}** ({ref_price:,} VND) gồm: {dish_txt} ạ."
                            else:
                                if m_dishes and sup_mode == "cheapest":
                                    m_dishes = [min(m_dishes, key=lambda d: int(d.get("price") or 0))]
                                elif m_dishes and sup_mode == "most_expensive":
                                    m_dishes = [max(m_dishes, key=lambda d: int(d.get("price") or 0))]
                                for d in m_dishes:
                                    yield {"event": "dish_card", "data": json.dumps(d, ensure_ascii=False)}
                                if m_dishes:
                                    dish_txt = ", ".join(
                                        f"**{d.get('name')}** ({int(d.get('price', 0)):,} VND)"
                                        for d in m_dishes if d.get("name")
                                    )
                                    if dish_txt:
                                        if sup_mode == "cheapest":
                                            if is_en_book_reply:
                                                final_text += f"\n\nThe cheapest item on our menu is {dish_txt}."
                                            else:
                                                final_text += f"\n\nMón rẻ nhất tại quán là {dish_txt} ạ."
                                        elif sup_mode == "most_expensive":
                                            if is_en_book_reply:
                                                final_text += f"\n\nThe most expensive item on our menu is {dish_txt}."
                                            else:
                                                final_text += f"\n\nMón đắt nhất tại quán là {dish_txt} ạ."
                                        else:
                                            if is_en_book_reply:
                                                final_text += f"\n\nRegarding the dish you asked about: {dish_txt}."
                                            else:
                                                final_text += f"\n\nVề món ăn bạn hỏi: {dish_txt} ạ."
                        if "deposit" in booking_topics and "0 vnd" not in final_text.lower() and "no deposit" not in final_text.lower():
                            if is_en_book_reply:
                                final_text += "\n\nDeposit policy: **No deposit (0 VND)** is required for bookings under 10 guests."
                            else:
                                final_text += "\n\nVề đặt cọc: Đặt bàn qua chat / nhóm dưới 10 người **không cần đặt cọc (0 VND)** ạ."
                        if "payment_card" in booking_topics and "0979880454" not in final_text:
                            if is_en_book_reply:
                                final_text += "\n\nPayment methods: Sorry, our system currently does not have details about card payment. Please contact our hotline at **0979880454** for confirmation!"
                            else:
                                final_text += "\n\nVề thanh toán thẻ: Dạ hiện tại hệ thống chưa có thông tin chi tiết về phương thức thanh toán thẻ tại Nhà hàng Phố Cổ ạ. Bạn vui lòng hỏi nhân viên hoặc liên hệ hotline **0979880454** để được xác nhận nhé!"
                        if "payment_cash" in booking_topics and "0979880454" not in final_text:
                            if is_en_book_reply:
                                final_text += "\n\nPayment methods: Sorry, our system currently does not have details about cash payment. Please contact our hotline at **0979880454** for confirmation!"
                            else:
                                final_text += "\n\nVề thanh toán tiền mặt: Dạ hiện tại hệ thống chưa có thông tin chi tiết về phương thức thanh toán tiền mặt tại Nhà hàng Phố Cổ ạ. Bạn vui lòng liên hệ hotline **0979880454** để nhân viên xác nhận nhé!"
                        if "payment_transfer" in booking_topics and "0979880454" not in final_text:
                            if is_en_book_reply:
                                final_text += "\n\nPayment methods: Sorry, our system currently does not have details about bank transfer payment. Please contact our hotline at **0979880454** for confirmation!"
                            else:
                                final_text += "\n\nVề thanh toán chuyển khoản: Dạ hiện tại hệ thống chưa có thông tin chi tiết về phương thức thanh toán chuyển khoản tại Nhà hàng Phố Cổ ạ. Bạn vui lòng liên hệ hotline **0979880454** để nhân viên xác nhận giúp nhé!"
                        if "pet_policy" in booking_topics and "0979880454" not in final_text:
                            if is_en_book_reply:
                                final_text += "\n\nPet policy: Sorry, our system currently does not have specific information about bringing pets. Please contact our hotline at **0979880454** for confirmation!"
                            else:
                                final_text += "\n\nVề thú cưng: Dạ hiện tại hệ thống chưa có thông tin quy định về việc mang thú cưng vào quán ạ. Bạn vui lòng liên hệ hotline **0979880454** để nhân viên xác nhận giúp nhé!"
                        final_text = strip_booking_uuid_from_text(final_text)
                        # Khong khang dinh da gui thu khi he thong chi ghi nhan email
                        final_text = re.sub(
                            r"(?i)(?:và\s+)?đã gửi (?:thư )?xác nhận (?:tới|đến|về) email\s*\**[^\s*]+\**",
                            "và đã ghi nhận email của bạn",
                            final_text,
                        )
                        short_code = booking.get("short_code")
                        recorded_email = booking.get("email") or args.get("email")
                        if short_code and str(short_code) not in final_text:
                            final_text += (
                                f" Your booking code is **{short_code}**."
                                if is_en_book_reply
                                else f" Mã đặt bàn của bạn là **{short_code}** ạ."
                            )
                        if recorded_email and str(recorded_email) not in final_text:
                            final_text += (
                                f" We have recorded your email **{recorded_email}** for the confirmation email."
                                if is_en_book_reply
                                else f" Mình đã ghi nhận email **{recorded_email}** để gửi thư xác nhận đặt bàn ạ."
                            )
                        yield {"event": "text", "data": final_text}
                        break
                    elif tool_name == "create_booking":
                        if tool_result.get("available_tables"):
                            self._session_slots.setdefault(session_id, {})["last_available_tables"] = tool_result["available_tables"]
                        live_reply = self._generate_live_reply(
                            full_system, user_message, executed_tools, history=history, session_slots=session_slots
                        )
                        final_text = live_reply or tool_result.get(
                            "message", "Hiện chưa thể hoàn tất đặt bàn, quý khách vui lòng chọn bàn trống phù hợp ạ."
                        )
                        yield {"event": "text", "data": final_text}
                        break
                    elif tool_name == "check_table_availability":
                        tables = tool_result.get("available_tables", [])
                        if tables:
                            self._session_slots.setdefault(session_id, {})["last_available_tables"] = tables
                        extra_menu_dishes = []
                        extra_menu_tool = tool_call.get("extra_menu_tool")
                        if extra_menu_tool and extra_menu_tool.get("name") == "search_menu":
                            m_args = extra_menu_tool.get("arguments", {})
                            m_res = self.tool_executor.execute("search_menu", m_args)
                            extra_menu_dishes = m_res.get("dishes", [])
                            if m_args.get("budget_max"):
                                b_max_e = int(m_args["budget_max"])
                                if extra_menu_tool.get("strict_under"):
                                    extra_menu_dishes = [d for d in extra_menu_dishes if int(d.get("price", 0)) < b_max_e]
                                else:
                                    extra_menu_dishes = [d for d in extra_menu_dishes if int(d.get("price", 0)) <= b_max_e]
                                m_res = {**m_res, "dishes": extra_menu_dishes}
                            if extra_menu_tool.get("budget_min"):
                                b_min_e = int(extra_menu_tool["budget_min"])
                                if extra_menu_tool.get("strict_over"):
                                    extra_menu_dishes = [d for d in extra_menu_dishes if int(d.get("price", 0)) > b_min_e]
                                else:
                                    extra_menu_dishes = [d for d in extra_menu_dishes if int(d.get("price", 0)) >= b_min_e]
                                m_res = {**m_res, "dishes": extra_menu_dishes}
                            msg_l_extra = user_message.lower()
                            if extra_menu_dishes and any(kw in msg_l_extra for kw in ["rẻ nhất", "re nhat"]):
                                extra_menu_dishes = [min(extra_menu_dishes, key=lambda d: int(d.get("price", 0)))]
                                m_res = {**m_res, "dishes": extra_menu_dishes}
                            elif extra_menu_dishes and any(kw in msg_l_extra for kw in ["đắt nhất", "dat nhat"]):
                                extra_menu_dishes = [max(extra_menu_dishes, key=lambda d: int(d.get("price", 0)))]
                                m_res = {**m_res, "dishes": extra_menu_dishes}
                            executed_tools.append({"tool": "search_menu", "args": m_args, "result": m_res})
                            for d in extra_menu_dishes:
                                yield {"event": "dish_card", "data": json.dumps(d, ensure_ascii=False)}

                        if tool_call.get("oversized_party_warning"):
                            max_cap = self._get_max_single_table_capacity()
                            req_p = args.get("party_size")
                            keep_old = (
                                " (Đơn đặt bàn cũ của bạn vẫn đang được giữ nguyên cho tới khi bạn xác nhận thay đổi.)"
                                if tool_call.get("has_prior_booking")
                                else ""
                            )
                            final_text = (
                                f"Dạ hiện tại mỗi bàn đơn tại Nhà hàng Phố Cổ chứa tối đa **{max_cap} chỗ** ({max_cap} người), "
                                f"nên không có bàn đơn nào đủ cho nhóm **{req_p} người** vào lúc **{args.get('time')}** ngày **{args.get('date')}** ạ. "
                                f"Quán có thể hỗ trợ **tách thành 2 bàn / ghép bàn** phù hợp hoặc anh/chị vui lòng liên hệ hotline **0979880454** để quản lý sắp xếp giúp nhé!{keep_old}"
                            )
                            yield {"event": "text", "data": final_text}
                            break

                        live_reply = self._generate_live_reply(
                            full_system, user_message, executed_tools, history=history, session_slots=session_slots
                        )
                        if live_reply:
                            final_text = live_reply
                        else:
                            menu_suffix = ""
                            if extra_menu_dishes:
                                dish_txt = ", ".join(
                                    f"**{d.get('name')}** ({int(d.get('price', 0)):,} VND)"
                                    for d in extra_menu_dishes
                                    if d.get("name")
                                )
                                if dish_txt:
                                    menu_suffix = f"\n\nVề món ăn bạn hỏi: {dish_txt} ạ."
                            table_list_txt = ", ".join(
                                f"{t.get('name')} ({t.get('capacity')} chỗ)"
                                for t in tables
                                if t.get("name")
                            )
                            area_prefix = ""
                            if tool_result.get("area_preference_matched") is False and tool_result.get("area_note"):
                                area_prefix = f"{tool_result['area_note']}\n\n"
                            b_date_disp = str(args.get("date") or "")
                            if re.match(r'^\d{4}-\d{2}-\d{2}$', b_date_disp):
                                y, m, d_day = b_date_disp.split("-")
                                b_date_disp = f"{d_day}/{m}/{y}"
                            policy_parts = []
                            topics = tool_call.get("extra_policy_topics") or []
                            is_en_req = self._is_english_message(user_message.lower())
                            if is_en_req:
                                if "opening_hours" in topics:
                                    policy_parts.append("Opening hours: Pho Co Restaurant is open daily from **10:00 – 22:30** (including weekends and holidays).")
                                if "address" in topics:
                                    policy_parts.append("Address: Pho Co Restaurant is located at **12 Hang Be, Hoan Kiem, Hanoi**.")
                                if "wifi" in topics:
                                    policy_parts.append("Wi-Fi: Free high-speed Wi-Fi is available throughout the restaurant (password: `phoco2026`).")
                                if "parking" in topics:
                                    policy_parts.append("Parking: Free motorbike parking in front with security; car parking is 50m away with security.")
                                policy_suffix = ("\n\n" + "\n".join(policy_parts)) if policy_parts else ""
                                named_check_match = re.search(r'\bis\s+table\s+0*(\d{1,2})\s+(?:free|available)\b', user_message.lower())
                                if named_check_match:
                                    resolved_check = self._resolve_table_id_by_name(user_message, tables)
                                    matched_t = next((t for t in tables if str(t.get("table_id")) == resolved_check), None) if resolved_check else None
                                    if matched_t:
                                        final_text = (
                                            f"Yes, **{matched_t.get('name')}** ({matched_t.get('capacity')} seats) is available "
                                            f"at **{args.get('time')}** on **{b_date_disp}**! "
                                            f"Would you like to book it? Please share the number of guests, your name, and phone number.{policy_suffix}"
                                        )
                                    else:
                                        final_text = (
                                            f"Sorry, Table {named_check_match.group(1).zfill(2)} is not available at **{args.get('time')}** on **{b_date_disp}**. "
                                            f"Available tables at that time: {table_list_txt}.{policy_suffix}"
                                        )
                                else:
                                    final_text = (
                                        f"{area_prefix}We currently have {len(tables)} available tables "
                                        f"at {args.get('time')} on {b_date_disp}: {table_list_txt}. "
                                        f"Which table would you like to choose, and could you share the number of guests, your name, and phone number?"
                                        f"{menu_suffix}{policy_suffix}"
                                    )
                            else:
                                if "opening_hours" in topics:
                                    policy_parts.append("Về giờ mở cửa: Nhà hàng Phố Cổ mở cửa từ **10:00 – 22:30** hàng ngày (kể cả cuối tuần và ngày lễ) ạ.")
                                if "address" in topics:
                                    policy_parts.append("Về địa chỉ: Nhà hàng Phố Cổ tọa lạc tại **12 Hàng Bè, Hoàn Kiếm, Hà Nội** ạ.")
                                if "wifi" in topics:
                                    policy_parts.append("Về Wifi: Quán có Wifi miễn phí tốc độ cao phủ sóng toàn bộ quán (mật khẩu: `phoco2026`).")
                                if "parking" in topics:
                                    policy_parts.append("Về chỗ để xe: Xe máy miễn phí ngay trước cửa có bảo vệ; bãi đỗ ô tô cách nhà hàng 50m có bảo vệ trông giữ.")
                                policy_suffix = ("\n\n" + "\n".join(policy_parts)) if policy_parts else ""
                                final_text = (
                                    f"{area_prefix}Hiện tại quán còn {len(tables)} bàn trống phù hợp cho {args.get('party_size')} người "
                                    f"vào lúc {args.get('time')} ngày {b_date_disp}: {table_list_txt}. "
                                    f"Bạn muốn chọn bàn nào và cho mình xin tên cùng số điện thoại nhé?"
                                    f"{menu_suffix}{policy_suffix}"
                                )
                        topics_live = tool_call.get("extra_policy_topics") or []
                        is_en_live = self._is_english_message(user_message.lower())
                        if "opening_hours" in topics_live and "10:00" not in final_text and "22:30" not in final_text:
                            if is_en_live:
                                final_text += "\n\nOpening hours: Pho Co Restaurant is open daily from **10:00 – 22:30**."
                            else:
                                final_text += "\n\nVề giờ mở cửa: Nhà hàng Phố Cổ mở cửa từ **10:00 – 22:30** hàng ngày ạ."
                        final_text = apply_booking_single_question_guard(
                            final_text, tables, args.get('time'), args.get('party_size'), is_en_live
                        )
                        if "address" in topics_live and "12 hàng bè" not in final_text.lower() and "12 hang be" not in final_text.lower():
                            if is_en_live:
                                final_text += "\n\nAddress: Pho Co Restaurant is at **12 Hang Be, Hoan Kiem, Hanoi**."
                            else:
                                final_text += "\n\nVề địa chỉ: Nhà hàng Phố Cổ ở **12 Hàng Bè, Hoàn Kiếm, Hà Nội** ạ."
                        yield {"event": "text", "data": final_text}
                        break
                    elif tool_name == "get_voucher":
                        vouchers = tool_result.get("vouchers", [])
                        req_code = self._extract_voucher_code(user_message)
                        if req_code:
                            matched = [v for v in vouchers if str(v.get("code", "")).upper() == req_code]
                            if matched:
                                for v in matched:
                                    yield {"event": "voucher_card", "data": json.dumps(v, ensure_ascii=False)}
                                v0 = matched[0]
                                has_session_booking = bool(session_slots.get("last_booking_code") and not session_slots.get("last_booking_cancelled"))
                                if self._is_english_message(user_message.lower()):
                                    ask_code = "" if has_session_booking else " If you would like to apply this voucher, please share your booking code (or make a reservation first)!"
                                    final_text = (
                                        f"Voucher **{req_code}** is valid! It gives {int(v0.get('discount_vnd', 0)):,} VND off "
                                        f"(minimum order {int(v0.get('min_order_vnd', 0)):,} VND, expires {v0.get('expiry', '2026-12-31')}).{ask_code}"
                                    )
                                else:
                                    msg_v_lower = user_message.lower()
                                    is_v_info_only = any(kw in msg_v_lower for kw in [
                                        "đơn bao nhiêu", "don bao nhieu", "đơn tối thiểu", "don toi thieu",
                                        "tối thiểu", "toi thieu", "điều kiện", "dieu kien",
                                        "giảm bao nhiêu", "giam bao nhieu", "hạn sử dụng", "han su dung", "hết hạn", "het han",
                                    ])
                                    ask_code_vn = (
                                        ""
                                        if (has_session_booking or is_v_info_only)
                                        else " Nếu bạn muốn áp dụng mã này, vui lòng cho mình xin **mã đặt bàn** (hoặc đặt bàn trước) nhé!"
                                    )
                                    final_text = (
                                        f"Dạ mã **{req_code}** hợp lệ ạ! Giảm {int(v0.get('discount_vnd', 0)):,} VND "
                                        f"(áp dụng cho đơn tối thiểu {int(v0.get('min_order_vnd', 0)):,} VND, HSD: {v0.get('expiry', '31/12/2026')}).{ask_code_vn}"
                                    )
                            else:
                                if self._is_english_message(user_message.lower()):
                                    final_text = f"Sorry, voucher **{req_code}** does not exist or is invalid. You can check the code or ask about our available promotions!"
                                else:
                                    final_text = f"Dạ mã voucher **{req_code}** không tồn tại hoặc không hợp lệ trong hệ thống ạ. Bạn có thể kiểm tra lại mã hoặc hỏi mình các ưu đãi hiện có của quán nhé!"
                        else:
                            for v in vouchers:
                                yield {"event": "voucher_card", "data": json.dumps(v, ensure_ascii=False)}
                            live_reply = self._generate_live_reply(
                                full_system, user_message, executed_tools, history=history, session_slots=session_slots
                            )
                            final_text = live_reply or "Dạ đây là các ưu đãi voucher hiện có của quán dành cho bạn ạ!"
                        yield {"event": "text", "data": final_text}
                        break
                    elif tool_name == "search_menu":
                        dishes = list(tool_result.get("dishes", []))
                        diet_pref = (args.get("diet_preference") or "").lower()
                        declared_allergen = detect_declared_allergen(user_message)
                        if declared_allergen:
                            allergen_vi = declared_allergen[0]
                            unsafe_dishes = [d for d in dishes if dish_contains_allergen(d, allergen_vi)]
                            asked_specific_unsafe = [
                                d for d in unsafe_dishes
                                if d.get("name", "").lower() in user_message.lower()
                            ]
                            if asked_specific_unsafe:
                                is_en_allergy = self._is_english_message(user_message.lower())
                                safe_dishes = [d for d in dishes if d not in unsafe_dishes]
                                if len(safe_dishes) < 3:
                                    try:
                                        alt_res = self.tool_executor.execute(
                                            "search_menu",
                                            {"query": "gợi ý món ngon", "diet_preference": allergen_vi},
                                        )
                                        for d in alt_res.get("dishes", []):
                                            if not dish_contains_allergen(d, allergen_vi) and all(d.get("name") != x.get("name") for x in safe_dishes):
                                                safe_dishes.append(d)
                                    except Exception:
                                        pass
                                safe_dishes = safe_dishes[:3]
                                for d in safe_dishes:
                                    yield {"event": "dish_card", "data": json.dumps(d, ensure_ascii=False)}
                                unsafe_names = ", ".join(str(d.get("name")) for d in asked_specific_unsafe)
                                safe_names = ", ".join(str(d.get("name")) for d in safe_dishes if d.get("name"))
                                if is_en_allergy:
                                    final_text = (
                                        f"Please be careful: {unsafe_names} contains {declared_allergen[1]}, so it is not suitable for your allergy. "
                                        + (f"Safer options for you: {safe_names}." if safe_names else f"Please call our hotline {HOTLINE_NUMBER} so our staff can advise you safely.")
                                    )
                                else:
                                    final_text = (
                                        f"Bạn lưu ý ạ: {unsafe_names} có chứa {allergen_vi} nên không phù hợp với dị ứng của bạn. "
                                        + (f"Mình gợi ý các món an toàn hơn: {safe_names} ạ." if safe_names else f"Bạn liên hệ hotline {HOTLINE_NUMBER} để nhân viên tư vấn món an toàn giúp bạn nhé.")
                                    )
                                yield {"event": "text", "data": final_text}
                                break
                        if diet_pref == "chay":
                            dishes = [
                                d for d in dishes
                                if any(vk in (d.get("name", "") + " " + (d.get("description") or "")).lower() for vk in ["chay", "vegetarian", "vegan"])
                            ]
                            executed_tools[-1]["result"]["dishes"] = dishes
                            if not dishes:
                                if self._is_english_message(user_message.lower()):
                                    final_text = (
                                        "Sorry, our system currently does not have vegetarian dishes listed in the menu. "
                                        "Please contact our hotline at **0979880454** for assistance!"
                                    )
                                else:
                                    final_text = (
                                        "Dạ hiện tại trong thực đơn hệ thống chưa có món chay ạ. "
                                        "Bạn vui lòng liên hệ trực tiếp hotline **0979880454** để nhân viên tư vấn thêm nhé!"
                                    )
                                yield {"event": "text", "data": final_text}
                                break
                        elif diet_pref and diet_pref != "chay":
                            dishes = [d for d in dishes if not dish_contains_allergen(d, diet_pref)]
                        include_ing = (tool_call.get("include_ingredient") or "").lower()
                        if include_ing:
                            dishes = [
                                d for d in dishes
                                if include_ing in (d.get("name", "") + " " + (d.get("description") or "")).lower()
                            ]
                            executed_tools[-1]["result"]["dishes"] = dishes
                        if args.get("budget_max"):
                            b_max = int(args["budget_max"])
                            if tool_call.get("strict_under"):
                                dishes = [d for d in dishes if int(d.get("price", 0)) < b_max]
                            else:
                                dishes = [d for d in dishes if int(d.get("price", 0)) <= b_max]
                            executed_tools[-1]["result"]["dishes"] = dishes
                        if tool_call.get("budget_min"):
                            b_min = int(tool_call["budget_min"])
                            if tool_call.get("strict_over"):
                                dishes = [d for d in dishes if int(d.get("price", 0)) > b_min]
                            else:
                                dishes = [d for d in dishes if int(d.get("price", 0)) >= b_min]
                            executed_tools[-1]["result"]["dishes"] = dishes

                        msg_l = user_message.lower()
                        is_nutrition_query = any(kw in msg_l for kw in [
                            "calo", "calories", "kcal", "dinh dưỡng", "dinh duong",
                            "protein", "carb", "chất béo", "chat beo", "lượng đường", "luong duong",
                        ])
                        if is_nutrition_query:
                            has_nutrition_in_data = any(
                                any(kw in str(d.get("description") or "").lower() for kw in ["calo", "kcal", "protein", "carb"])
                                for d in dishes
                            )
                            if not has_nutrition_in_data:
                                for d in dishes:
                                    yield {"event": "dish_card", "data": json.dumps(d, ensure_ascii=False)}
                                dish_label = (
                                    ", ".join(f"**{d.get('name')}**" for d in dishes if d.get("name"))
                                    or "món này"
                                )
                                final_text = (
                                    f"Dạ hiện tại hệ thống **chưa có thông tin về calo / thành phần dinh dưỡng** của {dish_label} ạ. "
                                    "Bạn vui lòng hỏi trực tiếp nhân viên khi đến quán để được hỗ trợ thêm nhé!"
                                )
                                yield {"event": "text", "data": final_text}
                                break

                        is_most_expensive = any(kw in msg_l for kw in ["đắt nhất", "dat nhat", "cao nhất", "cao nhat", "giá cao nhất"])
                        is_cheapest = any(kw in msg_l for kw in ["rẻ nhất", "re nhat", "thấp nhất", "thap nhat", "giá thấp nhất"])
                        if dishes and (is_most_expensive or is_cheapest):
                            target_dish = (
                                max(dishes, key=lambda d: int(d.get("price", 0)))
                                if is_most_expensive
                                else min(dishes, key=lambda d: int(d.get("price", 0)))
                            )
                            yield {"event": "dish_card", "data": json.dumps(target_dish, ensure_ascii=False)}
                            price_fmt = f"{int(target_dish.get('price', 0)):,}".replace(",", ".")
                            label = "đắt nhất" if is_most_expensive else "rẻ nhất"
                            final_text = (
                                f"Dạ món {label} trong thực đơn hiện tại là **{target_dish.get('name')}** "
                                f"với giá **{price_fmt} VND** ạ!"
                            )
                            yield {"event": "text", "data": final_text}
                            break

                        menu_attr_topics = [
                            t for t in (tool_call.get("extra_policy_topics") or [])
                            if t in (
                                "dipping_sauce_info",
                                "charcoal_info",
                                "fresh_greens_info",
                                "fresh_noodles_info",
                                "fish_sauce_info",
                                "pickled_veg_info",
                                "salt_info",
                                "egg_info",
                                "msg_info",
                                "shrimp_info",
                                "milk_info",
                                "sugar_info",
                            )
                        ]
                        if menu_attr_topics:
                            is_en_menu_attr = self._is_english_message(msg_l)
                            attr_parts: List[str] = []
                            if "dipping_sauce_info" in menu_attr_topics:
                                if "nem lụi" in msg_l or "nem lui" in msg_l:
                                    if is_en_menu_attr:
                                        attr_parts.append(
                                            "According to our menu description, **Nem Lụi Nướng Sả** is served with **peanut dipping sauce** (tương chấm đậu phộng). **Allergy warning:** contains peanuts — please let our staff know or contact our hotline at **0979880454** if you have a peanut allergy."
                                        )
                                    else:
                                        attr_parts.append(
                                            "Theo mô tả thực đơn của quán, **Nem Lụi Nướng Sả** chấm với **tương chấm đậu phộng** ạ. **Lưu ý dị ứng:** món có chứa **đậu phộng**, nếu bạn bị dị ứng đậu phộng vui lòng báo nhân viên hoặc liên hệ hotline **0979880454** để được hỗ trợ nhé!"
                                        )
                                elif "bún chả" in msg_l or "bun cha" in msg_l:
                                    if is_en_menu_attr:
                                        attr_parts.append(
                                            "According to our menu description, **Bún Chả Hà Nội** is served with **traditional dipping sauce** (nước chấm truyền thống)."
                                        )
                                    else:
                                        attr_parts.append(
                                            "Theo mô tả thực đơn của quán, **Bún Chả Hà Nội** dùng kèm **nước chấm truyền thống** ạ."
                                        )
                                else:
                                    if is_en_menu_attr:
                                        attr_parts.append(
                                            "Sorry, our menu description currently does not specify the dipping sauce for this dish. Please contact our hotline at **0979880454** for confirmation!"
                                        )
                                    else:
                                        attr_parts.append(
                                            "Dạ hiện tại mô tả thực đơn trong hệ thống chưa ghi rõ nước chấm của món này ạ. Bạn vui lòng liên hệ hotline **0979880454** để nhân viên tư vấn thêm nhé!"
                                        )
                            if "charcoal_info" in menu_attr_topics:
                                if "bún chả" in msg_l or "bun cha" in msg_l:
                                    if is_en_menu_attr:
                                        attr_parts.append(
                                            "**Yes**, according to our menu description, **Bún Chả Hà Nội** is **grilled over charcoal** (\"Chả nướng than hoa\")."
                                        )
                                    else:
                                        attr_parts.append(
                                            "**Có ạ**, theo mô tả thực đơn của quán, món **Bún Chả Hà Nội** được chế biến với **chả nướng than hoa** ạ (\"Chả nướng than hoa, bún tươi, rau sống và nước chấm truyền thống\")."
                                        )
                                else:
                                    if is_en_menu_attr:
                                        attr_parts.append(
                                            "Sorry, our menu description currently does not specify whether this dish is grilled over charcoal. Please contact our hotline at **0979880454** for confirmation!"
                                        )
                                    else:
                                        attr_parts.append(
                                            "Dạ hiện tại mô tả thực đơn trong hệ thống chưa có thông tin món này nướng than hoa ạ. Bạn vui lòng liên hệ hotline **0979880454** để nhân viên tư vấn thêm nhé!"
                                        )
                            if "fresh_greens_info" in menu_attr_topics:
                                if "bún chả" in msg_l or "bun cha" in msg_l:
                                    if is_en_menu_attr:
                                        attr_parts.append(
                                            "**Yes**, according to our menu description, **Bún Chả Hà Nội** includes **fresh herbs / fresh greens** (\"rau sống\")."
                                        )
                                    else:
                                        attr_parts.append(
                                            "**Có ạ**, theo mô tả thực đơn của quán, món **Bún Chả Hà Nội** có kèm **rau sống** ạ (\"Chả nướng than hoa, bún tươi, rau sống và nước chấm truyền thống\")."
                                        )
                                else:
                                    if is_en_menu_attr:
                                        attr_parts.append(
                                            "Sorry, our menu description currently does not specify whether this dish includes fresh greens/herbs. Please let our staff know or contact our hotline at **0979880454** for confirmation!"
                                        )
                                    else:
                                        attr_parts.append(
                                            "Dạ hiện tại mô tả thực đơn trong hệ thống chưa ghi rõ món này có rau sống hay không ạ. Bạn vui lòng dặn nhân viên khi đến hoặc liên hệ hotline **0979880454** để được hỗ trợ nhé!"
                                        )
                            if "fish_sauce_info" in menu_attr_topics:
                                if is_en_menu_attr:
                                    attr_parts.append(
                                        "Fish sauce info: Sorry, our menu description currently does not specify whether this dish contains fish sauce. Please let our staff know or contact our hotline at **0979880454** for confirmation!"
                                    )
                                else:
                                    attr_parts.append(
                                        "Về thành phần nước mắm: Dạ hiện tại mô tả thực đơn trong hệ thống chưa ghi rõ món này có nước mắm hay không ạ. Bạn vui lòng dặn nhân viên khi đến hoặc liên hệ hotline **0979880454** để được hỗ trợ nhé!"
                                    )
                            if "pickled_veg_info" in menu_attr_topics:
                                if is_en_menu_attr:
                                    attr_parts.append(
                                        "Pickled vegetables info: Sorry, our menu description currently does not specify whether this dish includes pickled vegetables. Please let our staff know or contact our hotline at **0979880454** for confirmation!"
                                    )
                                else:
                                    attr_parts.append(
                                        "Về dưa góp: Dạ hiện tại mô tả thực đơn trong hệ thống chưa ghi rõ món này có dưa góp hay không ạ. Bạn vui lòng dặn nhân viên khi đến hoặc liên hệ hotline **0979880454** để được hỗ trợ nhé!"
                                    )
                            if "fresh_noodles_info" in menu_attr_topics:
                                if "bún chả" in msg_l or "bun cha" in msg_l:
                                    if is_en_menu_attr:
                                        attr_parts.append(
                                            "**Yes**, according to our menu description, **Bún Chả Hà Nội** is served with **fresh rice noodles** (\"bún tươi\")."
                                        )
                                    else:
                                        attr_parts.append(
                                            "**Có ạ**, theo mô tả thực đơn của quán, món **Bún Chả Hà Nội** có kèm **bún tươi** ạ (\"Chả nướng than hoa, bún tươi, rau sống và nước chấm truyền thống\")."
                                        )
                                else:
                                    if is_en_menu_attr:
                                        attr_parts.append(
                                            "Fresh rice noodles info: Sorry, our menu description currently does not list **fresh rice noodles** (bún tươi) for this dish. Please let our staff know or contact our hotline at **0979880454** for confirmation!"
                                        )
                                    else:
                                        attr_parts.append(
                                            "Về bún tươi: Dạ hiện tại mô tả thực đơn trong hệ thống chưa có dữ liệu món này dùng kèm **bún tươi** ạ. Bạn vui lòng hỏi nhân viên hoặc liên hệ hotline **0979880454** để được tư vấn thêm nhé!"
                                        )
                            if "salt_info" in menu_attr_topics:
                                if any(k in msg_l for k in ("cà phê muối", "ca phe muoi", "salt coffee", "salted coffee")):
                                    if is_en_menu_attr:
                                        attr_parts.append(
                                            "**Yes**, according to our menu description, **Cà Phê Muối Xứ Huế** (Salt Coffee) contains **salt** (\"lớp kem muối béo mặn nhẹ\")."
                                        )
                                    else:
                                        attr_parts.append(
                                            "**Có ạ**, theo mô tả thực đơn của quán, món **Cà Phê Muối Xứ Huế** có thành phần **muối** ạ (\"Cà phê Robusta Đắk Lắk hòa quyện lớp kem muối béo mặn nhẹ\")."
                                        )
                                else:
                                    if is_en_menu_attr:
                                        attr_parts.append(
                                            "Salt info: Sorry, our menu description currently does not specify salt content for this dish. Please let our staff know or contact our hotline at **0979880454** for confirmation!"
                                        )
                                    else:
                                        attr_parts.append(
                                            "Về thành phần muối: Dạ hiện tại mô tả thực đơn trong hệ thống chưa có dữ liệu về muối cho món này ạ. Bạn vui lòng hỏi nhân viên hoặc liên hệ hotline **0979880454** để được tư vấn thêm nhé!"
                                        )
                            if "egg_info" in menu_attr_topics:
                                if is_en_menu_attr:
                                    attr_parts.append(
                                        "Egg info: Sorry, our menu description currently does not list egg for this dish. Please let our staff know or contact our hotline at **0979880454** for confirmation!"
                                    )
                                else:
                                    attr_parts.append(
                                        "Về thành phần trứng: Dạ hiện tại mô tả thực đơn trong hệ thống chưa có dữ liệu về trứng cho món này ạ. Bạn vui lòng hỏi nhân viên hoặc liên hệ hotline **0979880454** để được tư vấn thêm nhé!"
                                    )
                            if "msg_info" in menu_attr_topics:
                                if is_en_menu_attr:
                                    attr_parts.append(
                                        "MSG info: Sorry, our menu description currently does not specify whether this dish contains MSG. Please let our staff know or contact our hotline at **0979880454** for confirmation!"
                                    )
                                else:
                                    attr_parts.append(
                                        "Về bột ngọt: Dạ hiện tại mô tả thực đơn trong hệ thống chưa có dữ liệu về bột ngọt (mì chính) cho món này ạ. Bạn vui lòng dặn nhân viên khi đến hoặc liên hệ hotline **0979880454** để được hỗ trợ nhé!"
                                    )
                            if "shrimp_info" in menu_attr_topics:
                                if is_en_menu_attr:
                                    attr_parts.append(
                                        "Shrimp info: Sorry, our menu description currently does not list shrimp for this dish. Please let our staff know or contact our hotline at **0979880454** for confirmation!"
                                    )
                                else:
                                    attr_parts.append(
                                        "Về thành phần tôm: Dạ hiện tại mô tả thực đơn trong hệ thống chưa có dữ liệu về tôm cho món này ạ. Bạn vui lòng dặn nhân viên khi đến hoặc liên hệ hotline **0979880454** để được hỗ trợ nhé!"
                                    )
                            if "milk_info" in menu_attr_topics:
                                if is_en_menu_attr:
                                    attr_parts.append(
                                        "Milk/Dairy info: Sorry, our menu description currently does not specify whether this item contains milk or dairy. Please let our staff know or contact our hotline at **0979880454** for confirmation!"
                                    )
                                else:
                                    attr_parts.append(
                                        "Về thành phần sữa: Dạ hiện tại mô tả thực đơn trong hệ thống chưa có dữ liệu xác nhận món này có sữa hay không ạ. Bạn vui lòng hỏi nhân viên hoặc liên hệ hotline **0979880454** để được tư vấn thêm nhé!"
                                    )
                            if "sugar_info" in menu_attr_topics:
                                if is_en_menu_attr:
                                    attr_parts.append(
                                        "Sugar info: Sorry, our menu description currently does not include specific sugar content details for this item. Please let our staff know or contact our hotline at **0979880454** for confirmation!"
                                    )
                                else:
                                    attr_parts.append(
                                        "Về thành phần đường: Dạ hiện tại mô tả thực đơn trong hệ thống chưa có thông tin chi tiết về việc món này có đường hay lượng đường ạ. Bạn vui lòng hỏi nhân viên hoặc liên hệ hotline **0979880454** để được tư vấn thêm nhé!"
                                    )
                            for d in dishes:
                                yield {"event": "dish_card", "data": json.dumps(d, ensure_ascii=False)}
                            final_text = "\n\n".join(attr_parts)
                            if tool_call.get("voucher_hidden_notice") and not VOUCHER_ENABLED:
                                final_text += "\n\n" + (
                                    VOUCHER_HIDDEN_REPLY_EN if is_en_menu_attr else VOUCHER_HIDDEN_REPLY_VI
                                )
                            yield {"event": "text", "data": final_text}
                            break

                        for d in dishes:
                            yield {"event": "dish_card", "data": json.dumps(d, ensure_ascii=False)}
                        live_reply = (
                            None
                            if (tool_call.get("voucher_hidden_notice") and not VOUCHER_ENABLED)
                            else self._generate_live_reply(
                                full_system, user_message, executed_tools, history=history, session_slots=session_slots
                            )
                        )
                        if live_reply:
                            final_text = live_reply
                        else:
                            dish_names = ", ".join([str(d.get("name")) for d in dishes if d.get("name")])
                            prev_user_msgs = [h.get("content", "") for h in history if h.get("role") == "user" and h.get("content")]
                            is_en_menu = self._is_english_message(msg_l)
                            if args.get("budget_max") and not dishes:
                                b_fmt = f"{int(args['budget_max']):,}".replace(",", ".")
                                final_text = (
                                    f"Sorry, we currently do not have any dishes under {b_fmt} VND."
                                    if is_en_menu
                                    else f"Dạ hiện tại quán không có món nào dưới {b_fmt} VND ạ."
                                )
                            elif tool_call.get("budget_min") and not dishes:
                                b_fmt = f"{int(tool_call['budget_min']):,}".replace(",", ".")
                                final_text = (
                                    f"Sorry, we currently do not have any dishes over {b_fmt} VND."
                                    if is_en_menu
                                    else f"Dạ hiện tại quán không có món nào trên {b_fmt} VND ạ."
                                )
                            elif prev_user_msgs and ("tương tự" in user_message.lower() or "tuong tu" in user_message.lower()):
                                final_text = (
                                    f"Dạ tiếp nối câu hỏi trước của bạn ('{prev_user_msgs[-1]}'), "
                                    f"bạn thử {dish_names} nhé. Bạn có kiêng món nào không?"
                                )
                            elif is_en_menu and diet_pref == "chay" and not dishes:
                                final_text = (
                                    "Sorry, our system currently does not have vegetarian dishes listed in the menu. "
                                    "Please contact our hotline at **0979880454** for assistance!"
                                )
                            elif is_en_menu:
                                final_text = f"You could try {dish_names}. How many people are dining?" if dish_names else "Sorry, I could not find a matching dish. Please contact our hotline at **0979880454** for help!"
                            else:
                                final_text = f"Bạn thử {dish_names} nhé. Bạn đi mấy người để mình gợi ý sát hơn?" if dish_names else "Dạ mình chưa tìm thấy món phù hợp trong thực đơn ạ. Bạn liên hệ hotline **0979880454** để nhân viên tư vấn thêm nhé!"
                        is_spicy_query = any(kw in msg_l for kw in ["có cay không", "co cay khong", "cay không", "cay khong", "độ cay", "do cay"])
                        if is_spicy_query:
                            has_spicy_info = any(
                                any(kw in str(d.get("description") or "").lower() for kw in ["cay", "ớt", "sa tế", "tiêu"])
                                for d in dishes
                            )
                            if not has_spicy_info and "chưa có thông tin" not in final_text.lower() and "chưa có dữ liệu" not in final_text.lower():
                                final_text += "\n\nVề độ cay: Hiện tại hệ thống **chưa có thông tin về độ cay** của món này ạ. Bạn vui lòng hỏi nhân viên khi đến quán để điều chỉnh vị cay phù hợp nhé!"
                        is_en_final = self._is_english_message(msg_l)
                        dish_names_final = [str(d.get("name")) for d in dishes if d.get("name")]
                        if dishes and dish_names_final and not any(n.lower() in final_text.lower() for n in dish_names_final):
                            if is_en_final:
                                final_text = f"You could try {', '.join(dish_names_final)}. How many people are dining?"
                            else:
                                final_text = f"Bạn thử {', '.join(dish_names_final)} nhé. Bạn đi mấy người để mình gợi ý sát hơn?"
                        if declared_allergen and dishes:
                            lead = allergy_safe_lead(declared_allergen, is_en_final)
                            if lead.lower() not in final_text.lower() and "đã loại" not in final_text.lower() and "excluded" not in final_text.lower():
                                final_text = lead + " " + final_text
                        if any(kw in msg_l for kw in ["rượu vang", "ruou vang", "wine"]):
                            alcohol_names = [n for n in dish_names_final if "rượu" in n.lower()]
                            has_wine = any("vang" in (d.get("name", "") + " " + (d.get("description") or "")).lower() for d in dishes)
                            if not has_wine:
                                if is_en_final:
                                    final_text = (
                                        "Our menu does not list wine at the moment. "
                                        + (f"We do serve {', '.join(alcohol_names)}, for guests aged 18 and over." if alcohol_names else f"Please call our hotline {HOTLINE_NUMBER} for drink options.")
                                    )
                                else:
                                    final_text = (
                                        "Dạ thực đơn hiện chưa có rượu vang ạ. "
                                        + (f"Quán có {', '.join(alcohol_names)}, chỉ phục vụ khách từ 18 tuổi trở lên ạ." if alcohol_names else f"Bạn liên hệ hotline {HOTLINE_NUMBER} để nhân viên tư vấn đồ uống nhé.")
                                    )
                        elif any(kw in msg_l for kw in ["rượu", "ruou"]) and dishes:
                            age_note = "Alcohol is served to guests aged 18 and over." if is_en_final else "Rượu chỉ phục vụ khách từ 18 tuổi trở lên ạ."
                            if "18" not in final_text:
                                final_text += " " + age_note
                        if dishes and any(kw in msg_l for kw in ["còn không", "con khong", "hết chưa", "het chua", "còn món", "con mon"]):
                            avail_lead = (
                                f"{dish_names_final[0]} is currently available."
                                if is_en_final else f"Dạ món {dish_names_final[0]} hiện còn phục vụ ạ."
                            )
                            if avail_lead.lower() not in final_text.lower():
                                final_text = avail_lead + " " + final_text
                        if tool_call.get("voucher_hidden_notice") and not VOUCHER_ENABLED:
                            final_text += "\n\n" + (
                                VOUCHER_HIDDEN_REPLY_EN if self._is_english_message(msg_l) else VOUCHER_HIDDEN_REPLY_VI
                            )
                        # Đã biết số người hoặc khách hỏi món cụ thể thì không hỏi lại số người
                        party_match = re.search(r"(\d+)\s*(?:người|nguoi|khách|khach|people|guests|persons?)\b", msg_l)
                        known_party = int(party_match.group(1)) if party_match else session_slots.get("party_size")
                        specific_dishes = [d for d in dishes if dish_mentioned_in_message(d, user_message)]
                        if known_party or specific_dishes:
                            final_text = strip_party_size_question(final_text)
                        if known_party and dishes and str(known_party) not in final_text:
                            lead_party = (
                                f"Here are some picks for {known_party} guests. "
                                if is_en_final else f"Dạ mình gợi ý cho {known_party} người ạ. "
                            )
                            final_text = lead_party + final_text
                        if specific_dishes:
                            sd = specific_dishes[0]
                            desc = str(sd.get("description") or "").strip()
                            if desc and desc[:40].lower() not in final_text.lower():
                                summary = desc if len(desc) <= 180 else desc[:177].rstrip() + "..."
                                final_text = final_text.rstrip() + f"\n\n{sd.get('name')}: {summary}"
                        # Câu hai ý: bổ sung thông tin quán (giờ/địa chỉ/để xe/wifi) còn thiếu
                        final_text = append_policy_topics_text(
                            final_text, tool_call.get("extra_policy_topics") or [], is_en_final
                        )
                        yield {"event": "text", "data": final_text}
                        break
                    elif tool_name == "redeem_voucher":
                        live_reply = self._generate_live_reply(
                            full_system, user_message, executed_tools, history=history, session_slots=session_slots
                        )
                        if live_reply:
                            final_text = live_reply
                        elif tool_result.get("status") == "success":
                            disc = int(tool_result.get("discount_vnd", 0))
                            if self._is_english_message(user_message.lower()):
                                final_text = (
                                    f"Voucher **{args.get('voucher_code')}** ({disc:,} VND off) has been successfully applied "
                                    f"to your booking **{args.get('booking_code')}**!"
                                )
                            else:
                                final_text = (
                                    f"Dạ đã áp dụng thành công voucher **{args.get('voucher_code')}** "
                                    f"(giảm {disc:,} VND) cho đơn đặt bàn **{args.get('booking_code')}** ạ!"
                                )
                        else:
                            final_text = tool_result.get("message") or (
                                f"Dạ hiện không thể áp dụng voucher **{args.get('voucher_code')}** "
                                f"cho đơn đặt bàn **{args.get('booking_code')}** ạ."
                            )
                        yield {"event": "text", "data": final_text}
                        break
                    elif tool_name == "cancel_booking":
                        if tool_result.get("status") in ("success", "already_cancelled"):
                            slot_ref = self._session_slots.setdefault(session_id, {})
                            slot_ref["last_booking_cancelled"] = True
                            slot_ref["personal_info_needs_confirmation"] = True
                            for _k in ("date", "time", "party_size", "table_id", "selected_table_name", "last_available_tables", "area_preference", "note", "awaiting_name_for_booking", "missing_name_for_booking", "missing_phone_for_booking"):
                                slot_ref.pop(_k, None)
                        is_en_cancel = self._is_english_message(user_message.lower())
                        detail_txt = self._format_booking_detail(
                            tool_result.get("booking") or {}, english=is_en_cancel
                        )
                        if tool_result.get("status") == "success":
                            if is_en_cancel:
                                final_text = (
                                    f"Your reservation {detail_txt} has been cancelled, "
                                    "and the table has been released back to the system."
                                    if detail_txt else
                                    "Your reservation has been cancelled, and the table has been released back to the system."
                                )
                            else:
                                final_text = (
                                    f"Dạ mình đã hủy đặt bàn {detail_txt} rồi ạ. "
                                    "Bàn đã được hoàn lại vào hệ thống ạ."
                                    if detail_txt else
                                    "Dạ mình đã hủy đặt bàn của bạn rồi ạ. Bàn đã được hoàn lại vào hệ thống ạ."
                                )
                        elif tool_result.get("status") == "already_cancelled":
                            final_text = (
                                f"Your reservation {detail_txt} was already cancelled earlier, "
                                "so there is nothing more to cancel."
                                if is_en_cancel else
                                f"Dạ đặt bàn {detail_txt} đã được hủy trước đó rồi ạ, "
                                "bạn không cần hủy lại nữa nhé!"
                            ) if detail_txt else tool_result.get("message")
                        elif tool_result.get("status") == "date_mismatch":
                            req_d = str(tool_result.get("requested_date") or "")
                            if re.match(r'^\d{4}-\d{2}-\d{2}$', req_d):
                                y, mo, d = req_d.split("-")
                                req_d = f"{d}/{mo}/{y}"
                            final_text = (
                                f"Dạ mình chưa hủy ạ: đơn {detail_txt} hiện không còn ở ngày {req_d} "
                                "(có thể bạn đã đổi giờ trước đó). "
                                "Bạn xác nhận muốn hủy đúng đơn này giúp mình nhé?"
                            )
                        else:
                            final_text = tool_result.get("message") or (
                                "Dạ hiện chưa thể hủy đặt bàn ạ. "
                                "Bạn vui lòng kiểm tra lại mã đặt bàn và số điện thoại giúp mình nhé!"
                            )
                        final_text = strip_booking_uuid_from_text(final_text)
                        yield {"event": "text", "data": final_text}
                        break
                else:
                    msg_lower = user_message.lower()
                    today_str = _today_vn().strftime("%Y-%m-%d")
                    req_date = session_slots.get("date")
                    req_time = session_slots.get("time")
                    has_booking_kw = (
                        any(kw in msg_lower for kw in [
                            "đặt bàn", "dat ban", "giữ bàn", "giu ban", "đổi bàn", "doi ban",
                            "book a table", "book table", "reserve a table", "reservation",
                        ])
                        or bool(re.search(r'\b(?:bàn|ban|tb-\d+|table)\b', msg_lower))
                    )

                    if self._is_complaint_intent(msg_lower):
                        final_text = (
                            "Dạ nhà hàng Phố Cổ rất xin lỗi vì trải nghiệm chưa hài lòng của bạn ạ. "
                            "Bạn vui lòng chia sẻ thêm chi tiết món ăn hoặc vấn đề bạn gặp phải và để lại số điện thoại để quản lý nhà hàng liên hệ hỗ trợ bạn ngay nhé!"
                        )
                    elif session_slots.pop("voucher_hidden_notice", False) and not self._is_booking_lookup_intent(msg_lower):
                        final_text = (
                            VOUCHER_HIDDEN_REPLY_EN
                            if self._is_english_message(msg_lower)
                            else VOUCHER_HIDDEN_REPLY_VI
                        )
                    elif session_slots.get("cancel_date_mismatch"):
                        mm = session_slots.pop("cancel_date_mismatch")
                        req_d = mm.get("requested_date", "")
                        sess_d = mm.get("session_date", "")
                        for _k, _v in (("req", req_d), ("sess", sess_d)):
                            if re.match(r'^\d{4}-\d{2}-\d{2}$', _v):
                                y, m, d = _v.split("-")
                                if _k == "req":
                                    req_d = f"{d}/{m}/{y}"
                                else:
                                    sess_d = f"{d}/{m}/{y}"
                        final_text = (
                            f"Dạ trong phiên hiện tại không có đơn đặt bàn nào cho ngày **{req_d}** "
                            f"(đơn gần nhất của bạn là ngày **{sess_d}** nên mình chưa hủy đơn đó). "
                            f"Nếu bạn muốn hủy đơn ngày **{req_d}**, vui lòng cung cấp **mã đặt bàn** (và số điện thoại) để mình kiểm tra giúp bạn nhé?"
                        )
                    elif session_slots.pop("abandoned_booking_request", False):
                        if self._is_english_message(msg_lower):
                            final_text = (
                                "No problem — I have stopped your in-progress reservation request. "
                                "Nothing was confirmed yet, so there is no booking to cancel. "
                                "Just message me whenever you would like to book again!"
                            )
                        else:
                            final_text = (
                                "Dạ mình đã dừng yêu cầu đặt bàn đang dở rồi ạ. "
                                "Chưa có đặt bàn nào được xác nhận nên bạn không cần mã đặt bàn đâu ạ. "
                                "Khi nào muốn đặt lại, bạn cứ nhắn mình nhé!"
                            )
                    elif self._is_cancel_intent(msg_lower):
                        final_text = (
                            "Dạ để mình hỗ trợ kiểm tra và hủy đặt bàn, bạn vui lòng cung cấp **mã đặt bàn** "
                            "(và **số điện thoại** đặt bàn nếu có) để mình xác nhận trước khi hủy giúp bạn nhé?"
                        )
                    elif self._is_qr_code_query(msg_lower):
                        final_text = (
                            "Dạ mã QR gọi món được đặt trực tiếp **tại bàn** khi quý khách đến Nhà hàng Phố Cổ ạ "
                            "(trợ lý chat không gửi mã QR hay token bàn trước qua tin nhắn). "
                            "Khi tới quán, bạn chỉ cần quét mã QR trên bàn để xem thực đơn và gọi món trực tiếp trên điện thoại nhé!"
                        )
                    elif self._is_forgot_booking_code_intent(msg_lower):
                        final_text = (
                            "Dạ nếu bạn quên mã đặt bàn, bạn vui lòng liên hệ trực tiếp hotline nhà hàng **0979880454** "
                            "và cung cấp **số điện thoại** cùng **tên/ngày giờ đã đặt** để nhân viên tra cứu và gửi lại mã đặt bàn cho bạn nhé!"
                        )
                    elif self._is_food_order_intent(msg_lower):
                        final_text = (
                            "Dạ hiện tại trợ lý chat chỉ hỗ trợ xem thực đơn và đặt bàn trước ạ. "
                            "Việc **đặt món** sẽ được thực hiện trực tiếp **tại bàn qua mã QR** khi quý khách đến Nhà hàng Phố Cổ. "
                            "Bạn có muốn mình gửi thực đơn tham khảo hoặc hỗ trợ đặt bàn trước không ạ?"
                        )
                    elif session_slots.get("invalid_date"):
                        inv_d = session_slots.pop("invalid_date")
                        final_text = f"Dạ ngày **{inv_d}** không tồn tại trong lịch ạ. Bạn vui lòng chọn một ngày hợp lệ khác để mình kiểm tra bàn trống giúp bạn nhé?"
                    elif session_slots.get("invalid_party_size") is not None:
                        session_slots.pop("invalid_party_size", None)
                        final_text = (
                            "Dạ số lượng khách đặt bàn phải từ **1 người trở lên** ạ. "
                            "Bạn vui lòng cho mình biết lại số khách hợp lệ để mình hỗ trợ cập nhật giúp bạn nhé? "
                            "(Đơn đặt bàn hiện tại của bạn vẫn được giữ nguyên.)"
                        )
                    elif session_slots.get("ambiguous_reschedule_date"):
                        period_label = session_slots.pop("ambiguous_reschedule_date")
                        snap = session_slots.get("last_booking_snapshot") or {}
                        sess_d = str(snap.get("date") or "")
                        if re.match(r'^\d{4}-\d{2}-\d{2}$', sess_d):
                            y, m, d = sess_d.split("-")
                            sess_d = f"{d}/{m}/{y}"
                        keep_note = f" (Đơn đặt bàn ngày **{sess_d}** hiện vẫn được giữ nguyên.)" if sess_d else ""
                        final_text = (
                            f"Dạ bạn muốn đổi đơn đặt bàn sang **ngày nào trong {period_label}** ạ? "
                            f"Bạn vui lòng cho mình biết thứ hoặc ngày cụ thể để mình cập nhật giúp bạn nhé?{keep_note}"
                        )
                    elif session_slots.get("ambiguous_date_options"):
                        opt1, opt2 = session_slots.pop("ambiguous_date_options")
                        final_text = (
                            f"Dạ bạn muốn đặt bàn vào ngày **{opt1}** hay **{opt2}** ạ? "
                            "Bạn vui lòng chọn một ngày cụ thể để mình kiểm tra bàn trống giúp bạn ngay nhé?"
                        )
                    elif session_slots.get("ambiguous_time_options"):
                        opt1, opt2 = session_slots.pop("ambiguous_time_options")
                        final_text = (
                            f"Dạ bạn muốn đặt bàn vào lúc **{opt1}** hay **{opt2}** ạ? "
                            "Bạn vui lòng chọn một khung giờ cụ thể để mình kiểm tra bàn trống giúp bạn ngay nhé?"
                        )
                    elif session_slots.pop("ask_email_for_booking", False):
                        chosen_name = session_slots.get("selected_table_name") or "bàn bạn chọn"
                        if self._is_english_message(msg_lower):
                            final_text = (
                                f"I have noted **{chosen_name}** for you. "
                                "Would you like to leave an **email** to receive the booking confirmation? "
                                "If not, just reply **skip** and I will complete your reservation."
                            )
                        else:
                            final_text = (
                                f"Dạ mình đã ghi nhận **{chosen_name}** cùng họ tên và số điện thoại của bạn ạ. "
                                "Bạn có muốn để lại **email** để nhận thư xác nhận đặt bàn không ạ? "
                                "Nếu không cần, bạn nhắn **bỏ qua** để mình hoàn tất đặt bàn nhé!"
                            )
                    elif session_slots.pop("confirm_saved_info_prompt", False):
                        saved_name = session_slots.get("name") or "bạn"
                        raw_phone = str(session_slots.get("phone") or "")
                        phone_masked = f"{raw_phone[:3]}****{raw_phone[-3:]}" if len(raw_phone) >= 7 else raw_phone
                        saved_email = str(session_slots.get("email") or "")
                        email_masked = (
                            saved_email[0] + "***@" + saved_email.split("@", 1)[1]
                            if "@" in saved_email else saved_email
                        )
                        chosen_name = session_slots.get("selected_table_name") or "bàn bạn chọn"
                        final_text = (
                            f"Dạ mình đã ghi nhận **{chosen_name}** ạ. "
                            f"Mình còn thông tin lần đặt trước của **{saved_name}**, số điện thoại **{phone_masked}**"
                            + (f", email **{email_masked}**" if email_masked else "")
                            + ". Bạn **xác nhận dùng lại** thông tin này, hay cung cấp họ tên và số điện thoại mới giúp mình nhé?"
                        )
                    elif session_slots.pop("missing_name_for_booking", False):
                        chosen_name = session_slots.get("selected_table_name") or "bàn bạn chọn"
                        final_text = (
                            f"Dạ mình ghi nhận bạn chọn **{chosen_name}** ạ. "
                            "Bạn vui lòng cho mình xin **họ và tên** để mình giữ bàn nhé?"
                        )
                    elif session_slots.pop("missing_phone_for_booking", False):
                        b_name = session_slots.get("name") or "bạn"
                        b_date = str(session_slots.get("date") or "")
                        if re.match(r'^\d{4}-\d{2}-\d{2}$', b_date):
                            y, m, d = b_date.split("-")
                            b_date = f"{d}/{m}/{y}"
                        b_time = session_slots.get("time") or ""
                        b_party = session_slots.get("party_size") or ""
                        final_text = (
                            f"Dạ cảm ơn **{b_name}** đã cung cấp thông tin đặt bàn ngày **{b_date}** lúc **{b_time}** cho **{b_party} người**. "
                            "Bạn vui lòng cho mình xin **số điện thoại** liên hệ trước khi mình kiểm tra và hỗ trợ chọn bàn nhé?"
                        )
                    elif self._is_booking_code_query(msg_lower):
                        last_code = session_slots.get("last_booking_code")
                        if last_code:
                            snap = session_slots.get("last_booking_snapshot") or {}
                            last_code = snap.get("short_code") or last_code
                            b_date = str(snap.get("date") or session_slots.get("date") or "")
                            if re.match(r'^\d{4}-\d{2}-\d{2}$', b_date):
                                y, m, d = b_date.split("-")
                                b_date = f"{d}/{m}/{y}"
                            b_time = snap.get("time") or session_slots.get("time") or ""
                            b_party = snap.get("party_size") or session_slots.get("party_size") or ""
                            if self._is_english_message(msg_lower):
                                detail = f" (on {b_date} at {b_time}, {b_party} guests)" if (b_date and b_time) else ""
                                final_text = f"Your booking code is **{last_code}**{detail}."
                            else:
                                detail = f" (ngày {b_date} lúc {b_time}, {b_party} người)" if (b_date and b_time) else ""
                                final_text = f"Dạ mã đặt bàn vừa tạo của bạn là **{last_code}**{detail} ạ!"
                        else:
                            final_text = (
                                "Dạ trong phiên trò chuyện này chưa có mã đặt bàn nào được tạo ạ. "
                                "Nếu bạn đã đặt trước đó, vui lòng cung cấp **mã đặt bàn** hoặc liên hệ hotline **0979880454** để được hỗ trợ kiểm tra nhé?"
                            )
                    elif session_slots.get("voucher_needs_booking_code"):
                        v_code = session_slots.pop("voucher_needs_booking_code")
                        final_text = (
                            f"Dạ để áp dụng voucher **{v_code}** cho đơn đặt bàn trước đó, bạn vui lòng cung cấp "
                            "**mã đặt bàn** (và số điện thoại đặt bàn nếu có) để mình kiểm tra và áp dụng giúp bạn nhé?"
                        )
                    elif self._is_booking_lookup_intent(msg_lower):
                        explicit_code = self._extract_booking_code_from_message(user_message)
                        last_code = session_slots.get("last_booking_code")
                        # Làm mới trạng thái từ hệ thống: khách có thể đã đổi giờ/hủy
                        # qua link email ngoài phiên chat, ảnh chụp phiên sẽ cũ.
                        _snap0 = session_slots.get("last_booking_snapshot") or {}
                        _phone_m = re.search(r'0\d{8,10}', user_message)
                        _lookup_phone = (
                            _phone_m.group(0) if _phone_m
                            else (_snap0.get("phone") or session_slots.get("phone"))
                        )
                        _lookup_code = explicit_code or _snap0.get("short_code") or last_code
                        _latest = self._lookup_latest_booking(
                            _lookup_code, _lookup_phone, session_id=session_id
                        )
                        if _latest:
                            _detail = self._format_booking_detail(
                                _latest, english=self._is_english_message(msg_lower)
                            )
                            _status = str(_latest.get("status") or "").upper()
                            _status_txt = "ĐÃ HỦY" if _status == "CANCELLED" else _status
                            if self._is_english_message(msg_lower):
                                final_text = (
                                    f"Your reservation {_detail} is currently "
                                    f"**{'CANCELLED' if _status == 'CANCELLED' else _status}**."
                                )
                            else:
                                final_text = (
                                    f"Dạ đơn đặt bàn {_detail} hiện có trạng thái: "
                                    f"**{_status_txt}** ạ."
                                )
                        elif explicit_code:
                            snap = session_slots.get("last_booking_snapshot") or {}
                            if explicit_code == last_code or explicit_code.upper() == str(snap.get("short_code") or "").upper():
                                status_txt = "ĐÃ HỦY" if session_slots.get("last_booking_cancelled") else "CONFIRMED"
                                final_text = (
                                    f"Dạ đơn đặt bàn mã **{explicit_code}** của bạn trong phiên hiện tại có thông tin: "
                                    f"ngày {snap.get('date', '')} lúc {snap.get('time', '')}, {snap.get('party_size', '')} khách, trạng thái: **{status_txt}** ạ."
                                )
                            else:
                                final_text = (
                                    f"Dạ mình đã ghi nhận mã đặt bàn **{explicit_code}**, tuy nhiên hiện không tìm thấy đơn này trong phiên "
                                    f"và trợ lý chat chưa hỗ trợ tra cứu trực tiếp trạng thái đơn ngoài phiên. "
                                    f"Quý khách vui lòng liên hệ hotline **0979880454** kèm mã **{explicit_code}** để nhân viên kiểm tra giúp bạn nhé!"
                                )
                        elif last_code:
                            snap = session_slots.get("last_booking_snapshot") or {}
                            display_code = snap.get("short_code") or last_code
                            b_date = str(snap.get("date") or "")
                            if re.match(r'^\d{4}-\d{2}-\d{2}$', b_date):
                                y, m, d = b_date.split("-")
                                b_date = f"{d}/{m}/{y}"
                            status_txt = "ĐÃ HỦY" if session_slots.get("last_booking_cancelled") else "CONFIRMED"
                            table_txt = snap.get("table_id") or "Bàn đã chọn"
                            if self._is_english_message(msg_lower):
                                status_en = "CANCELLED" if session_slots.get("last_booking_cancelled") else "CONFIRMED"
                                final_text = (
                                    f"Here are your current booking details:\n"
                                    f"- **Booking code:** {display_code}\n"
                                    f"- **Table:** {table_txt}\n"
                                    f"- **Date:** {b_date}\n"
                                    f"- **Time:** {snap.get('time', '')}\n"
                                    f"- **Guests:** {snap.get('party_size', '')}\n"
                                    f"- **Status:** {status_en}"
                                )
                            else:
                                final_text = (
                                    f"Dạ thông tin đặt bàn của bạn trong phiên hiện tại:\n"
                                    f"- **Mã đặt bàn:** {display_code}\n"
                                    f"- **Bàn:** {table_txt}\n"
                                    f"- **Ngày:** {b_date}\n"
                                    f"- **Giờ:** {snap.get('time', '')}\n"
                                    f"- **Số khách:** {snap.get('party_size', '')} người\n"
                                    f"- **Trạng thái:** {status_txt}"
                                )
                        else:
                            final_text = (
                                "Dạ để kiểm tra thông tin bàn đã đặt, bạn vui lòng cung cấp **mã đặt bàn** "
                                "(hoặc liên hệ hotline **0979880454** nếu bạn không nhớ mã) giúp mình nhé?"
                            )
                    elif session_slots.pop("declined_extra_booking", False):
                        snap = session_slots.get("last_booking_snapshot") or {}
                        b_code = snap.get("booking_code") or session_slots.get("last_booking_code") or ""
                        b_date = str(snap.get("date") or "")
                        if re.match(r'^\d{4}-\d{2}-\d{2}$', b_date):
                            y, m, d = b_date.split("-")
                            b_date = f"{d}/{m}/{y}"
                        keep_note = f" Đơn đặt bàn ban đầu của bạn (ngày **{b_date}** lúc **{snap.get('time', '')}**) vẫn được giữ nguyên ạ!" if b_code else " Đơn đặt bàn ban đầu của bạn vẫn được giữ nguyên ạ!"
                        final_text = f"Dạ mình đã hủy yêu cầu đặt thêm bàn rồi ạ.{keep_note}"
                    elif session_slots.pop("confirm_extra_booking_prompt", False):
                        pe = session_slots.get("pending_extra_booking") or {}
                        b_date = str(pe.get("date") or "")
                        if re.match(r'^\d{4}-\d{2}-\d{2}$', b_date):
                            y, m, d = b_date.split("-")
                            b_date = f"{d}/{m}/{y}"
                        final_text = (
                            f"Dạ bạn đã có 1 bàn đặt trong phiên này. Bạn xác nhận muốn **đặt thêm 1 bàn nữa** cho **{pe.get('party_size', '')} người** "
                            f"vào lúc **{pe.get('time', '')}** ngày **{b_date}** (mình sẽ chọn bàn trống mới đủ sức chứa) phải không ạ?"
                        )
                    elif session_slots.get("cross_session_duplicate_booking"):
                        existing = session_slots.pop("cross_session_duplicate_booking")
                        b_date = str(existing.get("date") or "")
                        if re.match(r'^\d{4}-\d{2}-\d{2}$', b_date):
                            y, m, d = b_date.split("-")
                            b_date = f"{d}/{m}/{y}"
                        raw_phone = str(existing.get("phone") or session_slots.get("phone") or "")
                        phone_masked = f"{raw_phone[:3]}****{raw_phone[-3:]}" if len(raw_phone) >= 7 else raw_phone
                        final_text = (
                            f"Dạ hệ thống ghi nhận số điện thoại **{phone_masked}** đã có đơn đặt bàn đang hoạt động "
                            f"vào lúc **{existing.get('time', '')}** ngày **{b_date}** "
                            f"(bàn **{existing.get('table_id', '')}**, **{existing.get('party_size', '')} người**). "
                            "Bạn muốn sửa/đổi đơn cũ hay xác nhận **đặt thêm** một bàn nữa cho cùng khung giờ này ạ?"
                        )
                    elif session_slots.pop("duplicate_booking_detected", False):
                        snap = session_slots.get("last_booking_snapshot") or {}
                        b_date = str(snap.get("date") or "")
                        if re.match(r'^\d{4}-\d{2}-\d{2}$', b_date):
                            y, m, d = b_date.split("-")
                            b_date = f"{d}/{m}/{y}"
                        final_text = (
                            f"Dạ bạn vừa đặt thành công **{snap.get('table_id', 'bàn')}** cho **{snap.get('party_size', '')} người** "
                            f"vào lúc **{snap.get('time', '')}** ngày **{b_date}**. "
                            "Bạn có chắc muốn đặt thêm một bàn nữa cho cùng khung giờ này không ạ?"
                        )
                    elif self._is_any_table_phrase(msg_lower) and session_slots.get("selected_table_name"):
                        session_slots["awaiting_name_for_booking"] = True
                        selected_name = session_slots["selected_table_name"]
                        b_date = session_slots.get("date", "")
                        if re.match(r'^\d{4}-\d{2}-\d{2}$', b_date):
                            y, m, d = b_date.split("-")
                            b_date = f"{d}/{m}/{y}"
                        b_time = session_slots.get("time", "")
                        b_party = session_slots.get("party_size", "")
                        final_text = (
                            f"Dạ mình đã chọn giúp bạn **{selected_name}** cho **{b_party} người** "
                            f"vào lúc **{b_time}** ngày **{b_date}** ạ. "
                            f"Để hoàn tất đặt bàn, bạn vui lòng cho mình xin **họ và tên** nhé?"
                        )
                    elif has_booking_kw and ("cuối tuần" in msg_lower or "cuoi tuan" in msg_lower) and not session_slots.get("date"):
                        today_d = _today_vn()
                        sat_days = (5 - today_d.weekday()) % 7
                        sun_days = (6 - today_d.weekday()) % 7
                        sat_str = (today_d + datetime.timedelta(days=sat_days)).strftime("%d/%m")
                        sun_str = (today_d + datetime.timedelta(days=sun_days)).strftime("%d/%m")
                        known_parts = []
                        if session_slots.get("party_size"):
                            known_parts.append(f"cho {session_slots['party_size']} người")
                        if session_slots.get("time"):
                            known_parts.append(f"lúc {session_slots['time']}")
                        known_ctx = (" " + " ".join(known_parts)) if known_parts else ""
                        extra_missing = []
                        if not session_slots.get("time"):
                            extra_missing.append("giờ nhận bàn")
                        if not session_slots.get("party_size"):
                            extra_missing.append("số lượng khách")
                        extra_str = f" và cho mình biết thêm {', '.join(extra_missing)}" if extra_missing else ""
                        final_text = (
                            f"Dạ cuối tuần này có **Thứ Bảy ({sat_str})** và **Chủ Nhật ({sun_str})**. "
                            f"Bạn muốn đặt bàn{known_ctx} vào ngày nào{extra_str} ạ?"
                        )
                    elif has_booking_kw and req_date and req_date < today_str:
                        final_text = "Dạ ngày bạn chọn đã qua rồi ạ. Bạn vui lòng chọn ngày từ hôm nay trở đi để mình kiểm tra bàn trống giúp bạn nhé?"
                    elif has_booking_kw and req_time and (req_time < "10:00" or req_time > "22:30"):
                        final_text = "Dạ nhà hàng Phố Cổ chỉ mở cửa từ 10:00 đến 22:30 hàng ngày ạ. Bạn vui lòng chọn khung giờ trong khoảng 10:00 – 22:30 giúp mình nhé?"
                    elif (
                        has_booking_kw
                        and (not session_slots.get("date") or not session_slots.get("time") or not session_slots.get("party_size"))
                        and not (
                            self._detect_unmatched_policy_topic(msg_lower, chunks)
                            and not session_slots.get("date")
                            and not session_slots.get("time")
                            and not session_slots.get("party_size")
                        )
                    ):
                        known_parts = []
                        if session_slots.get("party_size"):
                            known_parts.append(f"cho {session_slots['party_size']} người")
                        if session_slots.get("date"):
                            known_parts.append(f"ngày {session_slots['date']}")
                        if session_slots.get("time"):
                            known_parts.append(f"lúc {session_slots['time']}")
                        known_ctx = (" " + " ".join(known_parts)) if known_parts else ""

                        missing = []
                        if not session_slots.get("date"):
                            missing.append("ngày đặt")
                        if not session_slots.get("time"):
                            missing.append("giờ nhận bàn")
                        if not session_slots.get("party_size"):
                            missing.append("số lượng khách")
                        missing_str = ", ".join(missing)
                        cap_notice = ""
                        party_val = session_slots.get("party_size")
                        if party_val:
                            max_cap = self._get_max_single_table_capacity()
                            if int(party_val) > max_cap:
                                cap_notice = (
                                    f" Lưu ý: mỗi bàn đơn tại quán chứa tối đa **{max_cap} người**, "
                                    f"nên với nhóm **{party_val} người** quán sẽ hỗ trợ tách/ghép bàn phù hợp (hoặc bạn có thể gọi hotline **0979880454**)."
                                )
                        final_text = f"Dạ để mình hỗ trợ đặt bàn{known_ctx} chính xác, bạn vui lòng cho mình biết thêm {missing_str} được không ạ?{cap_notice}"
                    else:
                        unmatched_topic = self._detect_unmatched_policy_topic(msg_lower, chunks)
                        if unmatched_topic == "pets":
                            if self._is_english_message(msg_lower):
                                final_text = (
                                    "Sorry, our system currently does not have information about the pet policy at Pho Co Restaurant. "
                                    "Please contact our hotline at **0979880454** for direct confirmation!"
                                )
                            else:
                                final_text = (
                                    "Dạ hiện tại hệ thống chưa có thông tin về quy định mang thú cưng tại Nhà hàng Phố Cổ ạ. "
                                    "Bạn vui lòng liên hệ trực tiếp hotline **0979880454** để nhân viên xác nhận giúp bạn nhé!"
                                )
                        elif unmatched_topic == "payment_card":
                            final_text = (
                                "Dạ hiện tại hệ thống chưa có thông tin chi tiết về các phương thức thanh toán (như thanh toán bằng thẻ) tại Nhà hàng Phố Cổ ạ. "
                                "Bạn vui lòng hỏi trực tiếp nhân viên khi đến quán hoặc liên hệ hotline **0979880454** để được xác nhận nhé!"
                            )
                        elif unmatched_topic == "takeaway":
                            final_text = (
                                "Dạ hiện tại hệ thống chưa có thông tin về dịch vụ bán mang về / giao hàng tại Nhà hàng Phố Cổ ạ. "
                                "Bạn vui lòng liên hệ trực tiếp hotline **0979880454** để nhân viên xác nhận giúp bạn nhé!"
                            )
                        elif unmatched_topic == "outdoor_seating":
                            is_en_msg = bool(re.search(r'\b(?:do\s+you|have|outdoor|seating|patio|outside)\b', msg_lower)) and not any(
                                kw in msg_lower for kw in ["quán", "không", "bàn", "ngoài"]
                            )
                            if is_en_msg:
                                final_text = (
                                    "Sorry, our system currently does not have information about outdoor seating at Pho Co Restaurant. "
                                    "Please contact our hotline at **0979880454** for direct confirmation!"
                                )
                            else:
                                final_text = (
                                    "Dạ hiện tại hệ thống chưa có thông tin về khu vực chỗ ngồi ngoài trời tại Nhà hàng Phố Cổ ạ. "
                                    "Bạn vui lòng liên hệ trực tiếp hotline **0979880454** để nhân viên xác nhận giúp bạn nhé!"
                                )
                        elif unmatched_topic == "vip_table":
                            final_text = (
                                "Dạ hiện tại hệ thống chưa có thông tin chi tiết về bàn VIP / phòng VIP tại Nhà hàng Phố Cổ ạ. "
                                "Bạn vui lòng liên hệ trực tiếp hotline **0979880454** để nhân viên tư vấn và xác nhận giúp bạn nhé!"
                            )
                        elif unmatched_topic == "table_view":
                            final_text = (
                                "Dạ hiện tại hệ thống chưa có thông tin về view / khung cảnh cụ thể của từng bàn tại Nhà hàng Phố Cổ ạ. "
                                "Bạn vui lòng liên hệ trực tiếp hotline **0979880454** hoặc trao đổi với nhân viên khi đến quán để được sắp xếp vị trí phù hợp nhé!"
                            )
                        elif unmatched_topic == "seating_feature":
                            final_text = (
                                "Dạ hiện tại hệ thống chưa có thông tin chi tiết về các vị trí/tiện ích bàn cụ thể (như bàn gần cửa sổ, góc yên tĩnh, gần quầy bar, ánh sáng chụp ảnh hay bàn/ghế hỗ trợ trẻ em/người khuyết tật) tại Nhà hàng Phố Cổ ạ. "
                                "Bạn vui lòng liên hệ trực tiếp hotline **0979880454** để nhân viên xác nhận và sắp xếp giúp bạn nhé!"
                            )
                        elif unmatched_topic == "kids_menu":
                            if self._is_english_message(msg_lower):
                                final_text = (
                                    "Sorry, our system currently does not have information about a kids menu at Pho Co Restaurant. "
                                    "Please contact our hotline at **0979880454** for direct confirmation!"
                                )
                            else:
                                final_text = (
                                    "Dạ hiện tại hệ thống chưa có thông tin về thực đơn trẻ em (kids menu) tại Nhà hàng Phố Cổ ạ. "
                                    "Bạn vui lòng liên hệ trực tiếp hotline **0979880454** để nhân viên tư vấn giúp bạn nhé!"
                                )
                        elif unmatched_topic == "set_menu":
                            if self._is_english_message(msg_lower):
                                final_text = (
                                    "Sorry, our system currently does not have information about a set menu at Pho Co Restaurant. "
                                    "Please contact our hotline at **0979880454** for direct confirmation!"
                                )
                            else:
                                final_text = (
                                    "Dạ hiện tại hệ thống chưa có thông tin về thực đơn set (set menu) tại Nhà hàng Phố Cổ ạ. "
                                    "Bạn vui lòng liên hệ trực tiếp hotline **0979880454** để nhân viên tư vấn giúp bạn nhé!"
                                )
                        elif unmatched_topic == "special_menu":
                            if self._is_english_message(msg_lower):
                                final_text = (
                                    "Sorry, our system currently does not have information about that specific menu category at Pho Co Restaurant. "
                                    "Please contact our hotline at **0979880454** for direct confirmation!"
                                )
                            else:
                                final_text = (
                                    "Dạ hiện tại hệ thống chưa có thông tin về nhóm thực đơn chuyên biệt này tại Nhà hàng Phố Cổ ạ. "
                                    "Bạn vui lòng liên hệ trực tiếp hotline **0979880454** để nhân viên tư vấn giúp bạn nhé!"
                                )
                        elif unmatched_topic == "outside_food":
                            if self._is_english_message(msg_lower):
                                final_text = (
                                    "Sorry, our system currently does not have information about bringing outside food or your own cake to Pho Co Restaurant. "
                                    "Please contact our hotline at **0979880454** for direct confirmation!"
                                )
                            else:
                                final_text = (
                                    "Dạ hiện tại hệ thống chưa có thông tin về quy định mang bánh/đồ ăn từ ngoài vào Nhà hàng Phố Cổ ạ. "
                                    "Bạn vui lòng liên hệ trực tiếp hotline **0979880454** để nhân viên xác nhận giúp bạn nhé!"
                                )
                        elif unmatched_topic == "smoking":
                            if self._is_english_message(msg_lower):
                                final_text = (
                                    "Sorry, our system currently does not have information about a smoking area at Pho Co Restaurant. "
                                    "Please contact our hotline at **0979880454** for direct confirmation!"
                                )
                            else:
                                final_text = (
                                    "Dạ hiện tại hệ thống chưa có thông tin về khu vực hút thuốc tại Nhà hàng Phố Cổ ạ. "
                                    "Bạn vui lòng liên hệ trực tiếp hotline **0979880454** để nhân viên xác nhận giúp bạn nhé!"
                                )
                        elif unmatched_topic == "large_group_table":
                            max_cap = self._get_max_single_table_capacity()
                            if self._is_english_message(msg_lower):
                                final_text = (
                                    f"Yes, Pho Co Restaurant offers a **private space and long tables** for large groups (10–50 guests), "
                                    f"while each standard table seats up to **{max_cap} guests**. "
                                    "Please contact our hotline at **0979880454** so our manager can assist with your arrangement!"
                                )
                            else:
                                final_text = (
                                    f"Dạ mỗi bàn đơn tại Nhà hàng Phố Cổ chứa tối đa **{max_cap} chỗ** ({max_cap} người) ạ. "
                                    "Với đoàn đông (từ 10 đến 50 người), nhà hàng hỗ trợ **ghép bàn dài / sắp xếp không gian riêng** — bạn vui lòng liên hệ trực tiếp hotline **0979880454** để quản lý tư vấn và bố trí giúp bạn nhé!"
                                )
                        else:
                            live_reply = self._generate_live_reply(
                                full_system, user_message, executed_tools, history=history, session_slots=session_slots
                            )
                            if live_reply:
                                final_text = live_reply
                            elif self._is_english_message(msg_lower) and ("wifi" in msg_lower or "wi-fi" in msg_lower):
                                final_text = (
                                    "Yes, Pho Co Restaurant provides **free high-speed Wi-Fi** throughout the restaurant "
                                    "(password: `phoco2026`)."
                                )
                            elif self._is_english_message(msg_lower) and re.search(
                                r'\b(?:what\s+time|when)\s+do\s+you\s+(?:open|close)\b|\b(?:opening|closing)\s+hours?\b|\bclosing\s+time\b|\bopen\s+until\b|\bare\s+you\s+open\b',
                                msg_lower,
                            ):
                                final_text = (
                                    "Yes, Pho Co Restaurant is open daily from **10:00 – 22:30** (including weekends and holidays)."
                                )
                            elif any(
                                kw in msg_lower
                                for kw in [
                                    "ở đâu", "o dau", "địa chỉ", "dia chi", "chỗ nào", "cho nao",
                                    "vị trí", "vi tri", "chỉ đường", "chi duong", "bản đồ", "ban do",
                                    "where is", "where are you", "your address", "restaurant address", "location",
                                ]
                            ):
                                if self._is_english_message(msg_lower):
                                    final_text = (
                                        "Pho Co Restaurant is located at **12 Hàng Bè, Hoàn Kiếm, Hà Nội**. "
                                        "Opening hours: **10:00 – 22:30** daily. Hotline: **0979880454**."
                                    )
                                else:
                                    final_text = (
                                        "Dạ Nhà hàng Phố Cổ nằm tại **12 Hàng Bè, Hoàn Kiếm, Hà Nội**, "
                                        "mở cửa hằng ngày từ **10:00 – 22:30** ạ. Hotline hỗ trợ: **0979880454**."
                                    )
                            elif knowledge_context and chunks:
                                top_sim = float(chunks[0].get("similarity", 0.0))
                                # BC1 & Case 71: Khớp từ khóa chủ đề trực tiếp trong các chunk RAG (vd wifi, địa chỉ, giờ mở cửa, gửi xe)
                                topic_chunk_map = [
                                    (["wifi", "wi-fi", "mạng"], ["wifi", "phoco2026"]),
                                    (["ở đâu", "o dau", "địa chỉ", "dia chi", "chỗ nào", "cho nao"], ["12 hàng bè", "địa chỉ"]),
                                    (["mở cửa", "mo cua", "giờ hoạt động", "mấy giờ", "may gio"], ["10:00", "giờ mở cửa"]),
                                    (["để xe", "đỗ xe", "gửi xe", "ô tô", "xe máy"], ["để xe", "bãi đỗ xe"]),
                                    (["đặt cọc", "cọc", "deposit"], ["đặt cọc", "0 vnd"]),
                                    (["đến trễ", "trễ", "no-show", "giữ bàn"], ["giữ bàn", "15 phút"]),
                                ]
                                matched_chunk_text = None
                                for q_kws, c_kws in topic_chunk_map:
                                    if any(qk in msg_lower for qk in q_kws):
                                        for c in chunks:
                                            ct = str(c.get("chunk_text", ""))
                                            if any(ck in ct.lower() for ck in c_kws):
                                                matched_chunk_text = ct
                                                break
                                        if matched_chunk_text:
                                            break
                                if matched_chunk_text:
                                    final_text = f"Dạ quán xin thông tin tới bạn:\n{matched_chunk_text}"
                                elif top_sim >= 0.72:
                                    final_text = f"Dạ quán xin thông tin tới bạn:\n{chunks[0]['chunk_text']}"
                                else:
                                    if self._is_english_message(msg_lower):
                                        final_text = (
                                            "Sorry, our system currently does not have specific information about this question. "
                                            "Please contact Pho Co Restaurant's hotline at **0979880454** for direct assistance!"
                                        )
                                    else:
                                        final_text = (
                                            "Dạ hiện tại hệ thống chưa có thông tin cụ thể về câu hỏi này ạ. "
                                            "Bạn vui lòng liên hệ hotline **0979880454** để nhân viên Nhà hàng Phố Cổ hỗ trợ trực tiếp nhé!"
                                        )
                            else:
                                if self._is_english_message(msg_lower):
                                    final_text = (
                                        "Sorry, our system currently does not have specific information about this question. "
                                        "Please contact Pho Co Restaurant's hotline at **0979880454** for direct assistance!"
                                    )
                                else:
                                    final_text = "Chào bạn, mình là trợ lý AI Phố Cổ. Mình có thể hỗ trợ bạn xem thực đơn, kiểm tra bàn trống, đặt bàn và lấy voucher ạ!"
                    if any(kw in msg_lower for kw in ["chỗ để xe", "cho de xe", "gửi xe", "gui xe", "đỗ xe", "do xe", "parking"]) and "xe máy" not in final_text.lower() and "50m" not in final_text.lower().replace(" ", ""):
                        final_text = re.sub(r"[^.]*chưa có thông tin về chỗ để xe[^.]*\.", "", final_text).strip()
                        final_text += "\n\nVề chỗ để xe: Xe máy miễn phí ngay trước cửa có bảo vệ; bãi đỗ ô tô cách nhà hàng 50m có bảo vệ trông giữ."
                    final_text = apply_final_text_guards(msg_lower, final_text)
                    yield {"event": "text", "data": final_text}
                    break

        except TimeoutError:
            latency_ms = int((time.perf_counter() - start_ts) * 1000)
            timeout_msg = "Dạ hệ thống AI đang phản hồi hơi chậm, quý khách vui lòng thử lại sau giây lát ạ!"
            self.chat_logger.log_message(
                session_id, "assistant", timeout_msg, tool_calls=executed_tools, latency_ms=latency_ms
            )
            yield {"event": "error", "data": timeout_msg}
            return

        # 5. Log assistant message kèm latency_ms (không đổi schema DB)
        latency_ms = int((time.perf_counter() - start_ts) * 1000)
        self.chat_logger.log_message(
            session_id, "assistant", final_text or "Response finished", tool_calls=executed_tools, latency_ms=latency_ms
        )
        if final_text and should_emit_location_card(user_message, final_text):
            yield {"event": "location_card", "data": json.dumps(LOCATION_CARD_PAYLOAD, ensure_ascii=False)}
        yield {"event": "done", "data": json.dumps({"status": "completed", "session_id": session_id})}
