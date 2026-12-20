import base64
import copy
import hashlib
import io
import json
from pathlib import Path
import tempfile
import threading
import unittest
from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric.ed25519 import Ed25519PrivateKey
import myplyr_updates as updates


class UpdatesTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.root = Path(self.tmp.name)
        self.assets = self.root / "assets"
        self.assets.mkdir()
        self.private = Ed25519PrivateKey.generate()
        self.public = self.private.public_key().public_bytes(serialization.Encoding.PEM, serialization.PublicFormat.SubjectPublicKeyInfo)
        (self.assets / "update-public.pem").write_bytes(self.public)
        self.state = {}
        self.launches = []
        self.ctx = {"APP_DIR": str(self.root), "ASSETS_DIR": str(self.assets), "APP_VERSION": "7.18", "_state_lock": threading.RLock(), "load_state": lambda: copy.deepcopy(self.state), "save_state": self.save, "launch_update_installer": self.launches.append}
        self.service = updates.UpdateService(self.ctx)
        self.binary = b"MZ" + b"verified installer payload" * 100
        self.manifest = self.sign(self.binary)

    def save(self, state):
        self.state = copy.deepcopy(state)

    def sign(self, payload, version="7.19.0"):
        release = {"app": "MyPlyr Desktop", "version": version, "filename": "MyPlyr_Setup_v" + version + ".exe", "url": "", "sha256": hashlib.sha256(payload).hexdigest(), "size": len(payload), "notes": ["تحسين التصفح"]}
        return {"release": release, "signature": base64.b64encode(self.private.sign(updates.canonical_release(release))).decode("ascii")}

    def test_version_comparison_and_reject_untrusted_fields(self):
        self.assertGreater(updates.version_key("7.18"), updates.version_key("7.9"))
        self.assertEqual(updates.version_key("7.19"), updates.version_key("7.19.0"))
        for version in ["latest", "7.2../a", "1", "7.1-beta", "9" * 100]:
            with self.assertRaises(ValueError): updates.version_key(version)

    def test_tampered_or_wrong_key_manifest_rejected(self):
        self.assertEqual(updates.verify_manifest(self.manifest, self.public)["version"], "7.19.0")
        changed = copy.deepcopy(self.manifest)
        changed["release"]["sha256"] = "0" * 64
        with self.assertRaises(ValueError): updates.verify_manifest(changed, self.public)
        other = Ed25519PrivateKey.generate().public_key().public_bytes(serialization.Encoding.PEM, serialization.PublicFormat.SubjectPublicKeyInfo)
        with self.assertRaises(ValueError): updates.verify_manifest(self.manifest, other)

    def test_requires_valid_https_and_blocks_downgrade_redirect(self):
        for source in ["http://example.com/release.json", "file:///a", "https://u:p@example.com/a", "https://example.com/a#fragment"]:
            with self.assertRaises(ValueError): updates.validate_https(source)
        self.assertEqual(updates.validate_https("https://example.com/a"), "https://example.com/a")
        with self.assertRaises(ValueError): updates._SecureRedirect().redirect_request(None, None, 302, "", {}, "http://example.com/a")

    def test_check_without_source_does_not_contact_network(self):
        self.assertFalse(self.service.check()["ok"])
        self.assertEqual(self.service.config({})["version"], "7.18")
        self.service.config({"url": "https://example.com/release.json"})
        with self.assertRaises(ValueError): self.service.config({"url": "http://bad.example/a"})
        self.assertEqual(self.state["app_updates"]["manifest_url"], "https://example.com/release.json")

    def test_verified_cache_survives_restart_and_launch_rechecks_hash(self):
        record = self.service._copy_verified(self.manifest, io.BytesIO(self.binary))
        restarted = updates.UpdateService(self.ctx)
        self.assertEqual(restarted.history()[0]["version"], "7.19.0")
        restarted.launch(record["id"])
        self.assertEqual(len(self.launches), 1)
        cached = self.service.directory / self.manifest["release"]["filename"]
        cached.write_bytes(b"MZ" + b"x" * (len(self.binary) - 2))
        with self.assertRaises(ValueError): restarted.launch(record["id"])
        self.assertEqual(len(self.launches), 1)

    def test_wrong_size_or_hash_never_produces_launchable_installer(self):
        for payload in [self.binary[:-1], self.binary + b"x", b"Z" * len(self.binary)]:
            with self.assertRaises(ValueError): self.service._copy_verified(self.manifest, io.BytesIO(payload))
        self.assertEqual(self.service.history(), [])
        self.assertEqual(list(self.service.directory.glob("*.part")), [])
        self.assertFalse((self.service.directory / self.manifest["release"]["filename"]).exists())

    def test_signed_non_executable_and_old_version_are_rejected(self):
        payload = b"invalid" * 100
        with self.assertRaises(ValueError): self.service._copy_verified(self.sign(payload), io.BytesIO(payload))
        with self.assertRaises(ValueError): self.service._copy_verified(self.sign(self.binary, "7.17"), io.BytesIO(self.binary))

    def test_api_requires_explicit_install_and_does_not_launch_on_import(self):
        accepted = updates.handle_api("/api/app_update_import", {"manifest": self.manifest}, self.ctx)
        self.assertTrue(accepted["available"])
        self.assertFalse(updates.handle_api("/api/app_update_install", {"id": "x"}, self.ctx)["ok"])
        self.assertEqual(self.launches, [])
        self.assertIsNone(updates.handle_api("/api/other", {}, self.ctx))

    def test_background_stage_keeps_failure_visible(self):
        self.service.accept(self.manifest)
        source = self.root / "bad.exe"
        source.write_bytes(self.binary[:-1])
        self.service.stage(str(source))
        for thread in threading.enumerate():
            if thread.name == "app-update-stage": thread.join(timeout=3)
        self.assertEqual(self.service.status["state"], "error")
        self.assertFalse(self.service.active)
        self.assertEqual(self.service.history(), [])

    def test_cached_previous_installer_available_after_upgrade(self):
        self.service._copy_verified(self.manifest, io.BytesIO(self.binary))
        upgraded_ctx = dict(self.ctx, APP_VERSION="7.20.0")
        upgraded = updates.UpdateService(upgraded_ctx)
        self.assertTrue(upgraded.history()[0]["older"])
        upgraded.launch(upgraded.history()[0]["id"])
        self.assertEqual(len(self.launches), 1)


if __name__ == "__main__": unittest.main()
