"""Offline command-line tests for the shell publish gate."""
import json
import os
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path
from zipfile import ZipFile

CHECK = Path(__file__).resolve().with_name("verify-release-config.py")
FIXTURE = (CHECK.parent.parent / "app/google-services.ci.json").read_bytes()
PRODUCT = "sample.lifetime"
PUBLIC_KEY = "syntheticBillingValue"
RELAY = "https://relay.example.org"


class ReleaseConfigTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        (self.root / "app").mkdir()
        (self.root / "app/google-services.ci.json").write_bytes(FIXTURE)
        self.path = self.root / "app/google-services.json"
        self.project = {"project_number": "123456789", "project_id": "sample-qa"}
        self.client = {
            "client_info": {
                "mobilesdk_app_id": "1:123456789:android:abcd1234567890",
                "android_client_info": {"package_name": "com.stillswarm.starter"},
            },
            "api_key": [{"current_key": "syntheticFirebaseValue"}],
        }
        self.config = {"project_info": self.project, "client": [self.client]}
        self.billing = {"BILLING_PRODUCT_ID": PRODUCT, "BILLING_PUBLIC_KEY": PUBLIC_KEY}

    def check(self, error=None, bundle=False):
        if self.config is not None:
            self.path.write_text(json.dumps(self.config), encoding="utf-8")
        env = {k: v for k, v in os.environ.items() if not k.startswith("BILLING_")}
        result = subprocess.run(
            [sys.executable, CHECK] + (["release.aab"] if bundle else []),
            cwd=self.root, env={**env, "FEEDBACK_RELAY_URL": RELAY, **self.billing}, capture_output=True, text=True,
        )
        if error is None:
            self.assertEqual(result.returncode, 0, result.stderr)
        else:
            self.assertEqual(result.returncode, 1)
            self.assertIn("::error", result.stderr)
            self.assertIn(error, result.stderr)
            self.assertNotIn(PUBLIC_KEY, result.stderr)
            self.assertNotIn("syntheticFirebaseValue", result.stderr)

    def test_missing_empty_and_malformed_json(self):
        self.config = None
        self.check("FIREBASE_GOOGLE_SERVICES_JSON")
        for raw in ("", "  ", "{bad", "null", "{}"):
            self.path.write_text(raw, encoding="utf-8")
            self.check("FIREBASE_GOOGLE_SERVICES_JSON")

    def test_billing_must_be_set_independently(self):
        for name in list(self.billing):
            original = self.billing.pop(name)
            self.check(name)
            for invalid in ("", "  \t", "placeholder", "YOUR_PUBLIC_KEY"):
                self.billing[name] = invalid
                self.check(name)
            self.billing[name] = original

    def test_feedback_requires_https_and_packaged_relay(self):
        for url in ("", "http://relay.example.org", "https://", "https://user@relay.example.org", "https://placeholder.invalid"):
            self.billing["FEEDBACK_RELAY_URL"] = url
            self.check("FEEDBACK_RELAY_URL")
        self.bundle()
        self.billing["FEEDBACK_RELAY_URL"] = "https://different.example.org"
        self.check("FEEDBACK_RELAY_URL", bundle=True)

    def test_fixture_and_partial_substitution(self):
        fixture = json.loads(FIXTURE)
        self.project["project_number"] = fixture["project_info"]["project_number"]
        self.check("project number")
        self.project["project_number"] = "123456789"
        self.client["api_key"] = fixture["client"][0]["api_key"]
        self.check("placeholder")
        self.config = fixture
        self.check("placeholder")

    def test_wrong_or_duplicate_android_client(self):
        self.config["client"].append(self.client)
        self.check("exactly one")
        self.config["client"].pop()
        self.client["client_info"]["android_client_info"]["package_name"] = "com.other"
        self.check("exactly one")

    def test_app_id_must_match_the_project(self):
        self.client["client_info"]["mobilesdk_app_id"] = "1:987654321:android:123abc"
        self.check("app ID")

    def bundle(self, key=PUBLIC_KEY, extra=b""):
        # All synthetic strings here have a single-byte length.
        def string(value):
            return bytes([len(value)]) + value.encode()

        resources = b"".join(string(v) for v in (
            self.project["project_id"], self.project["project_number"],
            self.client["client_info"]["mobilesdk_app_id"], self.client["api_key"][0]["current_key"],
        ))
        with ZipFile(self.root / "release.aab", "w") as aab:
            aab.writestr("base/resources.pb", resources + extra)
            aab.writestr("base/dex/classes.dex", string(PRODUCT) + b"\0" + string(RELAY) + b"\0")
            aab.writestr("base/dex/classes2.dex", string(key) + b"\0")

    def test_preflight_and_packaged_values(self):
        self.check()
        self.bundle()
        self.check(bundle=True)
        self.billing["BILLING_PRODUCT_ID"] = "lifetime"
        self.check("BILLING_PRODUCT_ID", bundle=True)

    def test_bundle_cannot_substitute_values_or_mix_in_fixture(self):
        self.bundle(key="other")
        self.check("BILLING_PUBLIC_KEY", bundle=True)
        self.bundle(extra=FIXTURE)
        self.check("placeholder", bundle=True)
        self.bundle()
        self.client["api_key"][0]["current_key"] = "other"
        self.check("API key", bundle=True)


if __name__ == "__main__":
    unittest.main()
