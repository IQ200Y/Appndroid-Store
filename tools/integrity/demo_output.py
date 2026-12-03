"""Prints normalized JSON for one clean and one rejected candidate."""
import json
import sys
import tempfile
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

from pipeline import Candidate, validate
from test_integrity import make_apk

with tempfile.TemporaryDirectory() as tmp:
    d = Path(tmp)
    clean = d / "clean.apk"
    make_apk(clean, "org.example.app", version="1.2.3")
    clean_c = Candidate("org.example.app", "Example", "1.2.3", "F-Droid",
                        "https://f-droid.org/repo/org.example.app_1.apk", [])

    modded = d / "modded.apk"
    make_apk(modded, "org.example.app", version="1.2.3",
             dex_markers=["Lcom/mod/menu/MainActivity;", "Lde/robv/android/xposed/XposedHelpers;"])
    mod_c = Candidate("org.example.app", "Example MOD Unlimited Money", "1.2.3", "Aptoide",
                      "https://pool.example/modded.apk", ["Unlimited Money", "Mod Menu"])

    hidden_mod = d / "hidden_mod.apk"
    make_apk(hidden_mod, "org.example.app", version="1.2.3",
             dex_markers=["Lcom/mod/menu/MainActivity;"])
    hidden_c = Candidate("org.example.app", "Example", "1.2.3", "Aptoide",
                         "https://pool.example/hidden.apk", [])

    mirror_clean = d / "mirror_clean.apk"
    make_apk(mirror_clean, "org.example.app", version="1.2.3")
    mirror_c = Candidate("org.example.app", "Example", "1.2.3", "LiteAPKs",
                         "https://cdn.example.com/example.apk", [])

    for label, candidate, path in (
        ("CLEAN", clean_c, clean),
        ("REJECTED_CHEAT_TAG", mod_c, modded),
        ("REJECTED_DEX_MOD", hidden_c, hidden_mod),
        ("MIRROR_CLEAN", mirror_c, mirror_clean),
    ):
        print(f"--- {label} ---")
        print(json.dumps(validate(candidate, str(path), "org.example.app"), indent=2))
