"""Check both runtime boundaries in the single distributable APK."""
import argparse
import io
import re
import zipfile
from importlib.util import module_from_spec, spec_from_file_location
from pathlib import Path

spec = spec_from_file_location("verify_legacy", Path(__file__).with_name("verify-lspatch.py"))
legacy = module_from_spec(spec)
spec.loader.exec_module(legacy)
PAYLOAD = "assets/toki/legacy-payload.apk"


def check_contents(archive, *, outer):
    """Only the outer Toki app can carry a single Toki compatibility APK."""
    apks = []
    for name in archive.namelist():
        path = name.replace("\\", "/").lower()
        if path.startswith("assets/lspatch/") or path.split("/")[-1] in {
            "loader.dex", "metaloader.dex", "liblspatch.so", "lspatch.jar",
        }:
            raise ValueError("LSPatch runtime found in Toki distribution")
        if path.endswith(".apk"):
            apks.append(name)
    if apks != ([PAYLOAD] if outer else []):
        raise ValueError("Unexpected APK contents in Toki distribution")


def module_build(archive):
    ids = set()
    for name in archive.namelist():
        if re.fullmatch(r"classes\d*\.dex", name):
            ids.update(re.findall(rb"toki-build-[a-f0-9]{32}\x00", archive.read(name)))
    if len(ids) != 1:
        raise ValueError("Missing or ambiguous Toki build identifier")
    return ids.pop()


def check_payload(archive, expected=None):
    check_contents(archive, outer=True)
    data = archive.read(PAYLOAD)
    if expected is not None and data != Path(expected).read_bytes():
        raise ValueError("Embedded Toki module differs from the current build")
    with zipfile.ZipFile(io.BytesIO(data)) as payload:
        check_contents(payload, outer=False)
        legacy.verify_payload(payload)
        if module_build(archive) != module_build(payload):
            raise ValueError("Toki application and compatibility module are from different builds")
        for key in ("toki-host-rules.tsv", "toki-extension-profile.properties", "toki-host-shapes.tsv"):
            if archive.read(key) != payload.read(key):
                raise ValueError("Runtime discovery profiles differ")


def verify(path, expected=None):
    with zipfile.ZipFile(path) as outer:
        check_payload(outer, expected)
        primary = set()
        for name in outer.namelist():
            if name.endswith(".dex"):
                primary.update(legacy.definitions(outer.read(name), "Lio/github/libxposed/api/XposedModule;"))
        if any(c.startswith(("Lde/robv/android/xposed/", "Lio/github/libxposed/api/")) for c in primary):
            raise ValueError("Unexpected framework API definitions")
        for entry, suffix in (("assets/xposed_init", "bootstrap.UniversalLegacyEntry"),
                              ("META-INF/xposed/java_init.list", "hook.TokiModule")):
            target = "io.github.meiyongai.toki.subtitle." + suffix
            if outer.read(entry).decode().strip() != target or "L" + target.replace(".", "/") + ";" not in primary:
                raise ValueError("Missing or incorrect Toki entry")
    print("PASS: unified Toki APK, modern entry, legacy bootstrap, matching profiles, no LSPatch runtime assets")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("apk")
    parser.add_argument("--expected-payload")
    args = parser.parse_args()
    verify(args.apk, args.expected_payload)
