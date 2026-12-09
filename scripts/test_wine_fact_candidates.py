import importlib.util
import unittest
from pathlib import Path


MODULE_PATH = Path(__file__).with_name("wine_fact_candidates.py")
SPEC = importlib.util.spec_from_file_location("wine_fact_candidates", MODULE_PATH)
module = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(module)


class WineFactCandidateTests(unittest.TestCase):
    def row(self, **overrides):
        row = {
            "outlet_id": "87",
            "product_id": "1914",
            "fact_key": "abv",
            "value": "11.5",
            "source_type": "producer",
            "source_name": "De Bortoli Wines",
            "source_url": "https://shop.debortoli.com.au/de-bortoli-kv-prosecco",
            "captured_at": "2026-12-09",
            "market": "AU",
            "vintage": "NV",
            "lot": "",
            "license_basis": "",
        }
        row.update(overrides)
        return row

    def registry(self, extras=None):
        row = {
            "shop.debortoli.com.au": {
                "source_type": "producer",
                "robots_status": "allowed",
                "terms_status": "allowed",
                "automated_status": "allowed",
                "reviewed_at": "2026-12-10",
                "license_basis": "producer_public_product_spec",
            }
        }
        row.update(extras or {})
        return row

    def test_official_abv_is_staged_without_production_update(self):
        candidate = module.validate_row(self.row(), self.registry())
        sql = module.insert_sql(candidate)

        self.assertIn("INSERT INTO wine_fact_candidate", sql)
        self.assertIn("'pending'", sql)
        self.assertNotIn("UPDATE product", sql)
        self.assertNotIn("product_wine_profile", sql)

    def test_protected_facts_reject_inferred_and_retail_sources(self):
        for source_type in ("inferred", "retailer"):
            with self.subTest(source_type=source_type):
                with self.assertRaises(module.CandidateValidationError):
                    module.validate_row(self.row(source_type=source_type), self.registry())

    def test_explicitly_excluded_domains_are_rejected(self):
        for url in (
            "https://www.vivino.com/wines/example",
            "https://www.danmurphys.com.au/product/example",
            "https://bws.com.au/product/example",
        ):
            with self.subTest(url=url):
                with self.assertRaises(module.CandidateValidationError):
                    module.validate_row(self.row(source_url=url), self.registry())

    def test_identity_data_can_use_open_licensed_catalogue_with_license_recorded(self):
        candidate = module.validate_row(self.row(
            fact_key="barcode",
            value="9300605094567",
            source_type="open_food_facts",
            source_name="Open Food Facts",
            source_url="https://world.openfoodfacts.org/product/9300605094567",
            vintage="",
            license_basis="ODbL-1.0",
        ), self.registry({
            "world.openfoodfacts.org": {
                "source_type": "open_food_facts",
                "robots_status": "path_allowed",
                "robots_disallowed_paths": "/api;/cgi;/facets",
                "terms_status": "unknown",
                "automated_status": "manual_only",
                "reviewed_at": "2026-12-10",
                "license_basis": "ODbL-1.0",
            }
        }))

        self.assertEqual(candidate["fact_key"], "barcode")
        self.assertEqual(candidate["license_basis"], "ODbL-1.0")

    def test_open_food_facts_api_path_is_blocked_for_automated_collection(self):
        with self.assertRaises(module.CandidateValidationError):
            module.validate_row(self.row(
                fact_key="barcode",
                value="9300605094567",
                source_type="open_food_facts",
                source_name="Open Food Facts API",
                source_url="https://world.openfoodfacts.org/api/v2/product/9300605094567",
                vintage="",
                license_basis="ODbL-1.0",
            ), self.registry({
                "world.openfoodfacts.org": {
                    "source_type": "open_food_facts",
                    "robots_status": "path_allowed",
                    "terms_status": "unknown",
                    "automated_status": "manual_only",
                    "robots_disallowed_paths": "/api;/cgi;/facets",
                    "robots_allowed_paths": "/cgi/product_image.pl;/cgi/opensearch.pl",
                    "reviewed_at": "2026-12-10",
                    "license_basis": "ODbL-1.0",
                }
            }), collection_mode="automated")

    def test_open_food_facts_robots_disallowed_path_is_rejected_in_manual_mode_too(self):
        with self.assertRaises(module.CandidateValidationError):
            module.validate_row(self.row(
                fact_key="barcode",
                value="9300605094567",
                source_type="open_food_facts",
                source_name="Open Food Facts API",
                source_url="https://world.openfoodfacts.org/cgi/search.pl?search_terms=wine",
                vintage="",
                license_basis="ODbL-1.0",
            ), self.registry({
                "world.openfoodfacts.org": {
                    "source_type": "open_food_facts",
                    "robots_status": "path_allowed",
                    "terms_status": "allowed",
                    "automated_status": "manual_only",
                    "robots_disallowed_paths": "/api;/cgi;/facets",
                    "reviewed_at": "2026-12-10",
                    "license_basis": "ODbL-1.0",
                }
            }), collection_mode="manual")

    def test_robots_longer_allow_rule_overrides_broader_disallow(self):
        candidate = module.validate_row(self.row(
            fact_key="barcode",
            value="9300605094567",
            source_type="open_food_facts",
            source_name="Open Food Facts permitted endpoint",
            source_url="https://world.openfoodfacts.org/cgi/opensearch.pl?q=wine",
            vintage="",
            license_basis="ODbL-1.0",
        ), self.registry({
            "world.openfoodfacts.org": {
                "source_type": "open_food_facts",
                "robots_status": "path_allowed",
                "terms_status": "allowed",
                "automated_status": "manual_only",
                "robots_disallowed_paths": "/api;/cgi;/facets",
                "robots_allowed_paths": "/cgi/opensearch.pl",
                "reviewed_at": "2026-12-10",
                "license_basis": "ODbL-1.0",
            }
        }))

        self.assertEqual(candidate["source_type"], "open_food_facts")

    def test_inferred_name_fields_are_explicitly_marked_inferred(self):
        candidate = module.validate_row(self.row(
            fact_key="varietal",
            value="Shiraz",
            source_type="inferred",
            source_name="WineLexicon product-name parser",
            source_url="",
            market="",
            vintage="",
            license_basis="",
        ), self.registry())

        self.assertEqual(candidate["source_type"], "inferred")

    def test_unregistered_domain_cannot_be_labeled_as_an_official_source(self):
        with self.assertRaises(module.CandidateValidationError):
            module.validate_row(self.row(source_url="https://unknown.example/product"), self.registry())

    def test_domain_with_unreviewed_terms_cannot_be_automated(self):
        registry = self.registry({
            "shop.debortoli.com.au": {
                "source_type": "producer",
                "robots_status": "allowed",
                "terms_status": "unknown",
                "automated_status": "manual_only",
                "reviewed_at": "2026-12-10",
                "license_basis": "producer_public_product_spec",
            }
        })
        candidate = module.validate_row(self.row(), registry, collection_mode="manual")
        self.assertEqual(candidate["collection_method"], "manual")
        with self.assertRaises(module.CandidateValidationError):
            module.validate_row(self.row(), registry, collection_mode="automated")

    def test_disagreeing_sources_remain_separate_unaveraged_candidates(self):
        registry = self.registry({
            "producer.example": {
                "source_type": "importer",
                "robots_status": "allowed",
                "terms_status": "allowed",
                "automated_status": "allowed",
                "reviewed_at": "2026-12-10",
                "license_basis": "producer_public_product_spec",
            }
        })
        first = module.insert_sql(module.validate_row(self.row(), registry))
        second = module.insert_sql(module.validate_row(self.row(
            value="12.0",
            source_type="importer",
            source_name="Importer",
            source_url="https://producer.example/technical-sheet",
        ), registry))

        self.assertIn("'11.5'::jsonb", first)
        self.assertIn("'12'::jsonb", second)
        self.assertNotIn("11.75", first + second)

    def test_threshold_abv_keeps_its_comparison_operator(self):
        candidate = module.validate_row(self.row(value="<0.5%"), self.registry())

        self.assertEqual(candidate["candidate_value"], {"operator": "<", "value": 0.5})
        self.assertIn('{"operator":"<","value":0.5}', module.insert_sql(candidate))


if __name__ == "__main__":
    unittest.main()
