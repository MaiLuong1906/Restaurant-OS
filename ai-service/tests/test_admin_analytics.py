from services.admin_analytics import (
    analyze_review_sentiment,
    forecast_ingredient_demand,
    optimize_weekly_schedule,
)


def test_sentiment_detects_red_alert_on_severe_keyword_even_with_3_stars():
    res = analyze_review_sentiment(3, "Món ăn ngon nhưng phát hiện có dị vật tóc trong tô phở")
    assert res["sentiment"] == "NEGATIVE"
    assert res["is_red_alert"] is True
    assert "Vệ sinh an toàn" in res["topics"]
    assert "Chất lượng món ăn" in res["topics"]


def test_sentiment_positive_review():
    res = analyze_review_sentiment(5, "Nhân viên nhiệt tình, món ăn rất ngon và giá hợp lý")
    assert res["sentiment"] == "POSITIVE"
    assert res["is_red_alert"] is False
    assert "Thái độ nhân viên" in res["topics"]
    assert "Giá cả" in res["topics"]


def test_demand_forecast_weekend_multiplier_and_integer_vnd():
    res = forecast_ingredient_demand(
        [
            {
                "inventory_item_id": "item-1",
                "name": "Thịt bò Wagyu",
                "current_stock": 2.0,
                "min_threshold": 3.0,
                "avg_daily_usage": 1.0,
                "unit_cost_vnd": 1_500_000,
            }
        ],
        factor="weekend",
        horizon_days=7,
    )
    assert res["multiplier"] == 1.35
    assert res["items_needing_reorder"] == 1
    assert isinstance(res["total_estimated_cost_vnd"], int)
    assert res["items"][0]["urgency"] == "CRITICAL"


def test_schedule_optimizer_respects_approved_leaves():
    res = optimize_weekly_schedule(
        staff_list=[
            {"user_id": "u1", "full_name": "Nguyễn A", "role": "WAITER"},
            {"user_id": "u2", "full_name": "Trần B", "role": "CHEF"},
        ],
        approved_leave_pairs=[("u1", "2026-12-12")],
        dates=["2026-12-08", "2026-12-09", "2026-12-10", "2026-12-11", "2026-12-12"],
    )
    assert all(
        not (a["user_id"] == "u1" and a["shift_date"] == "2026-12-12")
        for a in res["assignments"]
    )
    assert res["total_assigned_shifts"] > 0
