import sys
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT))

from scripts.ai_forecast_data_audit import audit_snapshot


def snapshot(**overrides):
    value = {
        "series": [
            {
                "productId": 1,
                "dates": ["2026-12-14", "2026-12-15", "2026-12-16"],
                "units": [2, 3, 0],
            },
            {
                "productId": 2,
                "dates": ["2026-12-14", "2026-12-15", "2026-12-16"],
                "units": [1, 0, 0],
            },
        ],
    }
    value.update(overrides)
    return value


class ForecastDataAuditTests(unittest.TestCase):
    def test_missing_stockout_and_calendar_evidence_blocks_model_promotion(self):
        report = audit_snapshot(snapshot())

        codes = {finding["code"] for finding in report["findings"]["blockers"]}
        self.assertIn("STOCKOUT_HISTORY_UNAVAILABLE", codes)
        self.assertIn("TRADING_CALENDAR_NOT_REPRESENTED", codes)
        self.assertEqual("BLOCKED", report["promotionGate"]["unitSalesModel"])
        self.assertEqual(["2026-12-16"], report["observation"]["allProductsZeroDays"])

    def test_empty_stockout_flags_are_not_reported_as_known_available_stock(self):
        report = audit_snapshot(snapshot(dataQuality={"stockoutHistory": "AVAILABLE"}))

        self.assertEqual(["UNAVAILABLE", "UNAVAILABLE"],
                         [item["stockoutStatus"] for item in report["series"]])
        codes = {finding["code"] for finding in report["findings"]["blockers"]}
        self.assertIn("STOCKOUT_HISTORY_UNVERIFIED", codes)

    def test_declared_stockout_labels_need_matching_quality(self):
        item = snapshot()["series"][0]
        item["stockoutFlags"] = [False, True, True]
        report = audit_snapshot(snapshot(series=[item], dataQuality={"stockoutHistory": "AVAILABLE"}))

        self.assertEqual("QUALITY_NOT_DECLARED", report["series"][0]["stockoutStatus"])
        codes = {finding["code"] for finding in report["findings"]["blockers"]}
        self.assertIn("STOCKOUT_HISTORY_UNVERIFIED", codes)

    def test_revenue_coverage_reports_rows_without_a_value(self):
        report = audit_snapshot(snapshot(salesDaily=[
            {"productId": 1, "date": "2026-12-14", "units": 2, "revenue": 8.0},
            {"productId": 1, "date": "2026-12-15", "units": 3},
            {"productId": 1, "date": "2026-12-16", "units": 0, "revenue": 0.0},
        ]))

        revenue = report["revenue"]
        self.assertEqual("AVAILABLE", revenue["status"])
        self.assertEqual(2, revenue["rowsWithRevenue"])
        self.assertEqual(1, revenue["rowsWithUnitsButNoRevenue"])
        self.assertAlmostEqual(2 / 5, revenue["unitShareWithRevenue"])
        self.assertIn("REVENUE_ROWS_INCOMPLETE",
                      {finding["code"] for finding in report["findings"]["warnings"]})

    def test_revenue_forecast_stays_blocked_until_promotions_are_available(self):
        report = audit_snapshot(snapshot(salesDaily=[
            {"productId": 1, "date": "2026-12-14", "units": 2, "revenue": 8.0},
        ], dataQuality={"promotions": "NOT_FETCHED"}))

        self.assertEqual("BLOCKED", report["promotionGate"]["revenueModel"])


if __name__ == "__main__":
    unittest.main()
