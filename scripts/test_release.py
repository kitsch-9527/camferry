import unittest

from release import HOST, PREFIX, merge_catalog, plugin_info


def row(package, code, **extras):
    return dict(package=package, versionCode=code, minApi=1, maxApi=1, minHost=8, **extras)


class ReleaseTest(unittest.TestCase):
    def setUp(self):
        self.host = row(HOST, 1000003)
        self.sony = row(PREFIX + "sonycam", 4, notes="ILCE-7S")
        self.other = row(PREFIX + "other", 2000000, notes="Other brand")
        self.catalog = dict(schema=1, components=[self.host, self.sony, self.other])

    def test_host_preserves_independent_plugins(self):
        new = row(HOST, 1000004)
        self.assertEqual(merge_catalog(self.catalog, [new])["components"],
                         [new, self.sony, self.other])

    def test_first_install_then_model_expansion(self):
        catalog = dict(schema=1, components=[self.host, self.other])
        first = merge_catalog(catalog, [self.sony])
        update = dict(self.sony, versionCode=5, notes="Two models")
        self.assertEqual(merge_catalog(first, [update])["components"],
                         [self.host, self.other, update])

    def test_reject_invalid_changes(self):
        for change in [self.sony, dict(self.sony, versionCode=3),
                       dict(self.sony, versionCode=5, minHost=1000004),
                       dict(self.sony, versionCode=5, minApi=2, maxApi=2)]:
            with self.assertRaises(ValueError):
                merge_catalog(self.catalog, [change])

    def test_allowlist(self):
        self.assertEqual(plugin_info("sonycam", "0.4.0")["brand"], "Sony")
        for plugin, version in [("sony", "1.0.1"), ("../sonycam", "0.4.0"), ("sonycam", "v1")]:
            with self.assertRaises(ValueError):
                plugin_info(plugin, version)
