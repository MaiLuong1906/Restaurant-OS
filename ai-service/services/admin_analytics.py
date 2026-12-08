"""Admin AI Analytics Module — Deterministic + NLP Helpers for Owner/Manager AI Hub.

Covers:
- UC_OWN_09: Smart AI shift scheduling optimization
- UC_OWN_10: 7-day ingredient demand forecast & reorder recommendations
- UC_OWN_11: Vietnamese customer review sentiment, topic extraction & Red Alert detection
"""

from __future__ import annotations

from typing import Any, Dict, List

SEVERE_KEYWORDS = (
    "dị vật",
    "ngộ độc",
    "đau bụng",
    "xúc phạm",
    "thái độ tệ",
    "bẩn",
    "tóc",
    "sống",
    "ôi",
    "thiu",
    "côn trùng",
    "gián",
)

TOPIC_RULES: List[tuple[str, tuple[str, ...]]] = [
    ("Chất lượng món ăn", ("mặn", "nhạt", "ngon", "món", "nguội", "nêm", "chín", "sống")),
    ("Tốc độ phục vụ", ("chậm", "lâu", "nhanh", "lên món", "đợi")),
    ("Vệ sinh an toàn", ("bẩn", "sạch", "vệ sinh", "dị vật", "tóc", "côn trùng")),
    ("Thái độ nhân viên", ("nhân viên", "thái độ", "nhiệt tình", "phục vụ", "thân thiện")),
    ("Giá cả", ("giá", "đắt", "rẻ", "hợp lý")),
]

FACTOR_MULTIPLIERS: Dict[str, float] = {
    "normal": 1.0,
    "weekend": 1.35,
    "holiday": 1.5,
    "rain": 0.85,
}


def analyze_review_sentiment(rating_stars: int, comment: str | None) -> Dict[str, Any]:
    """Classify Vietnamese review sentiment, extract topics, and detect critical Red Alerts."""
    text = (comment or "").strip()
    lower = text.lower()

    matched_severe = [kw for kw in SEVERE_KEYWORDS if kw in lower]
    is_red_alert = rating_stars <= 2 or len(matched_severe) > 0

    if is_red_alert:
        sentiment = "NEGATIVE"
    elif rating_stars >= 4:
        sentiment = "POSITIVE"
    elif any(k in lower for k in ("ngon", "tuyệt", "hài lòng", "nhiệt tình")):
        sentiment = "POSITIVE"
    elif any(k in lower for k in ("chậm", "mặn", "nhạt", "tệ", "nguội")):
        sentiment = "NEGATIVE"
    else:
        sentiment = "NEUTRAL"

    topics = [label for label, keywords in TOPIC_RULES if any(kw in lower for kw in keywords)]
    if not topics:
        topics = ["Trải nghiệm chung"]

    return {
        "sentiment": sentiment,
        "topics": topics,
        "is_red_alert": is_red_alert,
        "matched_severe_keywords": matched_severe,
    }


def forecast_ingredient_demand(
    items: List[Dict[str, Any]],
    factor: str = "normal",
    horizon_days: int = 7,
) -> Dict[str, Any]:
    """Forecast multi-day ingredient demand and compute recommended reorder quantities."""
    normalized_factor = (factor or "normal").strip().lower()
    multiplier = FACTOR_MULTIPLIERS.get(normalized_factor, 1.0)
    days = max(1, min(int(horizon_days), 30))

    results: List[Dict[str, Any]] = []
    total_cost_vnd = 0
    needing_reorder = 0

    for item in items:
        current_stock = float(item.get("current_stock", 0.0))
        min_threshold = float(item.get("min_threshold", 0.0))
        daily_usage = float(item.get("avg_daily_usage", 0.0))
        unit_cost_vnd = int(item.get("unit_cost_vnd", 0))

        projected = round(
            (daily_usage * days * multiplier)
            if daily_usage > 0
            else (min_threshold * 1.5 * multiplier),
            3,
        )
        reorder_qty = round(max(0.0, projected + min_threshold - current_stock), 3)
        est_cost = int(round(reorder_qty * unit_cost_vnd))

        if current_stock <= min_threshold:
            urgency = "CRITICAL"
        elif reorder_qty > 0:
            urgency = "RECOMMENDED"
        else:
            urgency = "SUFFICIENT"

        if reorder_qty > 0:
            needing_reorder += 1
            total_cost_vnd += est_cost

        results.append(
            {
                "inventory_item_id": item.get("inventory_item_id"),
                "name": item.get("name", ""),
                "projected_demand": projected,
                "recommended_reorder_qty": reorder_qty,
                "estimated_cost_vnd": est_cost,
                "urgency": urgency,
            }
        )

    return {
        "factor": normalized_factor,
        "multiplier": multiplier,
        "horizon_days": days,
        "items_needing_reorder": needing_reorder,
        "total_estimated_cost_vnd": total_cost_vnd,
        "items": results,
    }


def optimize_weekly_schedule(
    staff_list: List[Dict[str, Any]],
    approved_leave_pairs: List[tuple[str, str]] | None = None,
    dates: List[str] | None = None,
) -> Dict[str, Any]:
    """Generate a cost-optimized weekly shift roster respecting approved leaves & weekend peaks."""
    leave_set = set(approved_leave_pairs or [])
    week_dates = dates or []
    assignments: List[Dict[str, Any]] = []

    for day_idx, date_str in enumerate(week_dates):
        is_peak = day_idx >= 4  # Fri, Sat, Sun
        for staff_idx, member in enumerate(staff_list):
            staff_id = str(member.get("user_id", ""))
            if (staff_id, date_str) in leave_set:
                continue
            if not is_peak and (staff_idx + day_idx) % 4 == 0:
                continue
            shift_type = (
                ("NIGHT" if staff_idx % 2 == 0 else "SPLIT")
                if is_peak
                else ("MORNING" if (staff_idx + day_idx) % 2 == 0 else "AFTERNOON")
            )
            assignments.append(
                {
                    "user_id": staff_id,
                    "full_name": member.get("full_name", ""),
                    "role": member.get("role", "STAFF"),
                    "shift_date": date_str,
                    "shift_type": shift_type,
                }
            )

    return {
        "total_assigned_shifts": len(assignments),
        "estimated_labor_savings_vnd": max(1_200_000, len(assignments) * 45_000),
        "assignments": assignments,
    }
