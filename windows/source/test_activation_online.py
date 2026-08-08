"""Tests for the embedded 100-code activation system."""

from __future__ import annotations

import hashlib
import json
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

import activation_embedded as activation


class ActivationCodeTests(unittest.TestCase):
    def test_compact_code_is_normalized(self) -> None:
        self.assertEqual(
            activation.normalize_activation_code("jump abcd 1234 efgh"),
            "JUMP-ABCD-1234-EFGH",
        )

    def test_code_format_is_strict(self) -> None:
        self.assertTrue(
            activation.activation_code_is_well_formed(
                "JUMP-ABCD-1234-EFGH"
            )
        )
        self.assertFalse(
            activation.activation_code_is_well_formed("ABCD-1234-EFGH")
        )

    def test_embedded_allowlist_has_100_hashes(self) -> None:
        self.assertEqual(len(activation.ACTIVATION_HASHES), 100)

    def test_valid_code_uses_the_embedded_hash_allowlist(self) -> None:
        example = "JUMP-TEST-1234-ABCD"
        example_hash = hashlib.sha256(
            example.encode("utf-8")
        ).hexdigest()
        with patch.object(
            activation,
            "ACTIVATION_HASHES",
            frozenset({example_hash}),
        ):
            self.assertTrue(activation.activation_code_is_valid(example))

    def test_unknown_code_is_rejected(self) -> None:
        self.assertFalse(
            activation.activation_code_is_valid(
                "JUMP-0000-0000-0000"
            )
        )


class LocalReceiptTests(unittest.TestCase):
    def test_signed_receipt_is_accepted_only_on_bound_device(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "activation.json"
            with patch.object(
                activation,
                "activation_record_path",
                return_value=path,
            ):
                example = "JUMP-TEST-1234-ABCD"
                example_hash = hashlib.sha256(
                    example.encode("utf-8")
                ).hexdigest()
                with patch.object(
                    activation,
                    "ACTIVATION_HASHES",
                    frozenset({example_hash}),
                ):
                    activation.save_local_activation("device-a", example)
                self.assertTrue(
                    activation.local_activation_is_valid("device-a")
                )
                self.assertFalse(
                    activation.local_activation_is_valid("device-b")
                )

                record = json.loads(path.read_text(encoding="utf-8"))
                record["device_id"] = "device-b"
                path.write_text(
                    json.dumps(record),
                    encoding="utf-8",
                )
                self.assertFalse(
                    activation.local_activation_is_valid("device-a")
                )


if __name__ == "__main__":
    unittest.main()
