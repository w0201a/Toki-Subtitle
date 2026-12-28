"""Release checks use synthetic in-memory archives and never open a user APK."""
from importlib.util import module_from_spec, spec_from_file_location
from io import BytesIO
from pathlib import Path
import unittest
from zipfile import ZipFile


spec = spec_from_file_location("verify_universal", Path(__file__).with_name("verify-universal.py"))
verifier = module_from_spec(spec)
spec.loader.exec_module(verifier)


def archive(*names):
    result = BytesIO()
    with ZipFile(result, "w") as output:
        for name in names:
            output.writestr(name, b"synthetic")
    return ZipFile(result)


class DistributionTest(unittest.TestCase):
    def test_build_id_must_be_unique_and_complete(self):
        first = b"toki-build-" + b"a" * 32 + b"\0"
        second = b"toki-build-" + b"b" * 32 + b"\0"
        for data in (b"", first[:-2] + b"\0", first + second, first[:-1] + b"x\0", first * 2):
            with self.subTest(size=len(data)):
                stream = BytesIO()
                with ZipFile(stream, "w") as output:
                    output.writestr("classes2.dex", data)
                    output.writestr("assets/ignored.dex", first)
                with ZipFile(stream) as apk:
                    if data == first * 2:
                        self.assertEqual(first, verifier.module_build(apk))
                    else:
                        with self.assertRaisesRegex(ValueError, "build identifier"):
                            verifier.module_build(apk)

    def test_one_compatibility_module_only(self):
        with archive("classes.dex", verifier.PAYLOAD) as outer, archive("classes.dex") as inner:
            verifier.check_contents(outer, outer=True)
            verifier.check_contents(inner, outer=False)
        for names in [(), ("manager.apk",), (verifier.PAYLOAD, "other.APK")]:
            with self.subTest(names=names), archive(*names) as apk, self.assertRaises(ValueError):
                verifier.check_contents(apk, outer=True)
        with archive(verifier.PAYLOAD) as apk, self.assertRaises(ValueError):
            verifier.check_contents(apk, outer=False)

    def test_both_layers_reject_framework_files(self):
        for name in ("assets/lspatch/config.json", "assets/lspatch/loader.dex",
                     "assets/metaloader.dex", "lib/arm64-v8a/liblspatch.so", "assets/LSPatch.jar"):
            for outer in (True, False):
                entries = [verifier.PAYLOAD, name] if outer else [name]
                with self.subTest(name=name, outer=outer), archive(*entries) as apk:
                    with self.assertRaisesRegex(ValueError, "LSPatch runtime"):
                        verifier.check_contents(apk, outer=outer)

    def test_mismatched_module_fails_before_loading_nested_code(self):
        with archive(verifier.PAYLOAD) as apk, self.assertRaisesRegex(ValueError, "differs"):
            verifier.check_payload(apk, Path(__file__))


if __name__ == "__main__":
    unittest.main()
