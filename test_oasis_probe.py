"""Unit tests for oasis_probe.py lighting parameter guardrails."""

import unittest

import oasis_probe


class OasisProbeSetGuardrailTests(unittest.TestCase):
    def test_allows_valid_lighting_parameters(self):
        self.assertEqual(oasis_probe.parse_lighting_param("Power", "true"), ("Power", True))
        self.assertEqual(oasis_probe.parse_lighting_param("power", "false"), ("Power", False))
        self.assertEqual(oasis_probe.parse_lighting_param("Brightness", "75"), ("Brightness", 75))
        self.assertEqual(oasis_probe.parse_lighting_param("cct", "2400"), ("CCT", 2400))

    def test_rejects_arbitrary_or_system_parameters(self):
        for bad in (
            "System.Factory-Reset",
            "System.Wi-Fi-Reset",
            "Light.BLE Mesh Reset",
            "BLE Mesh Reset",
            "Reboot",
            "Automations",
            "Light.Power",
            "",
        ):
            with self.assertRaises(ValueError):
                oasis_probe.parse_lighting_param(bad, "true")

    def test_rejects_out_of_range_or_wrong_type_values(self):
        for name, val in (
            ("Power", "1"),
            ("Power", "yes"),
            ("Brightness", "0"),
            ("Brightness", "101"),
            ("Brightness", "true"),
            ("Brightness", "50.5"),
            ("CCT", "999"),
            ("CCT", "4001"),
            ("CCT", "warm"),
        ):
            with self.assertRaises(ValueError):
                oasis_probe.parse_lighting_param(name, val)

    def test_oauth_scope_includes_rainmaker_admin_scope(self):
        scopes = set(oasis_probe.SCOPE.split())
        self.assertTrue(
            {"openid", "email", "profile", "aws.cognito.signin.user.admin"}.issubset(scopes)
        )


if __name__ == "__main__":
    unittest.main()
