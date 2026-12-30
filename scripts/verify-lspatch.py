"""Check the entry Vector will select as well as the legacy module's API namespace."""
import argparse,io,json,struct,zipfile
from pathlib import Path

def definitions(data, expected_super="Lio/github/meiyongai/toki/privateapi/XposedModule;"):
    sc,so=struct.unpack_from("<II",data,56);tc,to=struct.unpack_from("<II",data,64);cc,co=struct.unpack_from("<II",data,96)
    strings=[]
    for index in range(sc):
        offset=struct.unpack_from("<I",data,so+4*index)[0]
        while data[offset]&128: offset+=1
        offset+=1;strings.append(data[offset:data.index(0,offset)].decode("utf-8",errors="replace"))
    types=[strings[struct.unpack_from("<I",data,to+4*i)[0]] for i in range(tc)]
    for i in range(cc):
        offset=co+32*i
        if types[struct.unpack_from("<I",data,offset)[0]]=="Lio/github/meiyongai/toki/subtitle/hook/TokiModule;":
            assert types[struct.unpack_from("<I",data,offset+8)[0]]==expected_super, "Business code still references unrelocated API"
    return {types[struct.unpack_from("<I",data,co+32*i)[0]] for i in range(cc)}
def verify_payload(archive):
    if any(name.startswith("META-INF/xposed/") for name in archive.namelist()):
        raise ValueError("Legacy payload advertises a modern Xposed entry; Vector would skip LegacyTokiEntry")
    classes=set()
    for name in archive.namelist():
        if name.endswith(".dex"): classes.update(definitions(archive.read(name)))
    assert not any(c.startswith(("Lde/robv/android/xposed/","Lio/github/libxposed/api/")) for c in classes), "Framework API definitions packaged under a forbidden namespace"
    assert "Lio/github/meiyongai/toki/privateapi/XposedModule;" in classes
    assert "Lio/github/meiyongai/toki/subtitle/hook/LegacyTokiEntry;" in classes
    assert "Lio/github/meiyongai/toki/subtitle/hook/TokiModule;" in classes
    assert archive.read("assets/xposed_init").decode().strip()=="io.github.meiyongai.toki.subtitle.hook.LegacyTokiEntry"
    for resource in ("toki-host-rules.tsv","toki-extension-profile.properties","toki-host-shapes.tsv"):
        assert archive.getinfo(resource).file_size>0

def verify(path):
    with zipfile.ZipFile(path) as archive:
        verify_payload(archive)
        print("PASS: legacy-only entry, private API, resource profiles; no forbidden framework API classes")
def verify_embedded(path, expected=None):
    """Verify the actual module selected in a local-mode TikTok, before installing it."""
    name = "assets/lspatch/modules/io.github.meiyongai.toki.subtitle.apk"
    with zipfile.ZipFile(path) as archive:
        modules = [n for n in archive.namelist() if n.startswith("assets/lspatch/modules/") and n.endswith(".apk")]
        if modules != [name]:
            raise ValueError("Expected only the embedded Toki module")
        config = "assets/lspatch/config.json"
        if archive.namelist().count(config) != 1 or json.loads(archive.read(config)).get("useManager") is not False:
            raise ValueError("Expected an unambiguous local-mode configuration")
        if not 0 < archive.getinfo(name).file_size <= 128 * 1024 * 1024:
            raise ValueError("Unexpected module size")
        data = archive.read(name)
    if expected and data != Path(expected).read_bytes():
        raise ValueError("Embedded Toki differs from the selected module")
    with zipfile.ZipFile(io.BytesIO(data)) as payload:
        verify_payload(payload)
    print("PASS: one local-mode Toki module with a legacy-only entry")

if __name__=="__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("apk")
    parser.add_argument("--embedded", action="store_true")
    parser.add_argument("--expected-module")
    args = parser.parse_args()
    if args.embedded:
        verify_embedded(args.apk, args.expected_module)
    else:
        if args.expected_module:
            parser.error("--expected-module requires --embedded")
        verify(args.apk)
