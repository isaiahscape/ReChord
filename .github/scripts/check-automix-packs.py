"""Checks every Automix add-on in a folder against what the app will accept."""
import hashlib
import pathlib
import sys
import zipfile

MODELS = ("beat_this_final0_q8.onnx", "vocals_umxhq_int8.onnx")
ABIS = ("arm64-v8a", "armeabi-v7a", "x86_64")

root = pathlib.Path(__file__).resolve().parents[2]
lines = (root / "app/src/main/assets/automix.properties").read_text(encoding="utf-8").splitlines()
want = dict(line.split("=", 1) for line in lines if line and not line.startswith("#"))

for abi in ABIS:
    pack = pathlib.Path(sys.argv[1]) / f"ReChord-Automix-{want['version']}_{abi}.zip"
    expected = {"libonnxruntime.so": want[f"engine.{abi}"], **{name: want[name] for name in MODELS}}
    with zipfile.ZipFile(pack) as files:
        assert sorted(files.namelist()) == sorted(expected), f"{pack.name} holds {files.namelist()}"
        for name, line in expected.items():
            data = files.read(name)
            found = f"{len(data)} {hashlib.sha256(data).hexdigest()}"
            assert found == line, f"{name} in {pack.name}: {found}, expected {line}"
    size = pack.stat().st_size / 1e6
    assert abs(size - int(want[f"download.{abi}"])) < 1.5, f"{pack.name} is {size:.1f} MB"
    print(f"{pack.name}: {size:.1f} MB, as the app expects")
