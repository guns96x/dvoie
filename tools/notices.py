"""Повні тексти ліцензій чужого коду для сайту (екран «Ліцензії» застосунку веде на /licenses.html, а той — сюди).

  hosting/notices.txt           — бібліотеки, шрифти, кодеки всередині WebRTC, SQLCipher, дані про смайли
  hosting/notices-signal.txt    — складники libsignal (їхній власний перелік для версії з build.gradle.kts)
  hosting/notices-maplibre.txt  — складники MapLibre (їхній власний перелік)

Запуск після зміни бібліотек: py -X utf8 -I tools/notices.py, далі git diff і firebase deploy --only hosting.
Що саме входить у збірку: cd android; .\\gradlew :app:dependencies --configuration playRuntimeClasspath"""
import pathlib, re, urllib.request
ROOT = pathlib.Path(__file__).resolve().parents[1]; H = "https://raw.githubusercontent.com/"
def get(p):
    t = urllib.request.urlopen(H + p, timeout=40).read().decode("utf-8", "replace").replace("\r\n", "\n").strip()
    assert len(t) > 200, p
    return "\n".join(l.rstrip() for l in t.split("\n"))
def ver(lib): return re.search(re.escape(lib) + r":([\w.\-]+)", (ROOT / "android/app/build.gradle.kts").read_text("utf-8"))[1]
LINE = "=" * 76
def sec(title, *texts): return f"{LINE}\n{title}\n{LINE}\n\n" + "\n\n".join(texts) + "\n"

out = ["Dvoie — third-party copyright notices and license texts\n",
  "Dvoie itself: GNU AGPL v3, https://dvoie-chat-1611.web.app/source.html\n"
  "Components of libsignal: /notices-signal.txt · components of MapLibre Native: /notices-maplibre.txt\n"
  "Apache-2.0 components are listed on /licenses.html; the text of that license is at the end of this file.\n",
  sec("SQLCipher for Android — https://github.com/sqlcipher/sqlcipher-android", get("sqlcipher/sqlcipher-android/master/LICENSE")),
  sec("LibTomCrypt (inside SQLCipher) — https://github.com/libtom/libtomcrypt", get("libtom/libtomcrypt/develop/LICENSE")),
  sec("MapLibre Native — https://github.com/maplibre/maplibre-native", get("maplibre/maplibre-native/main/LICENSE.md")),
  sec("WebRTC — https://webrtc.org", get("webrtc-sdk/webrtc/m125_release/LICENSE"), get("webrtc-sdk/webrtc/m125_release/PATENTS")),
  "Components inside the WebRTC library:\n"]
for t, *p in [("libvpx (VP8, VP9)", "webmproject/libvpx/main/LICENSE", "webmproject/libvpx/main/PATENTS"),
    ("libaom (AV1)", "mozilla/aom/master/LICENSE", "mozilla/aom/master/PATENTS"), ("dav1d (AV1)", "videolan/dav1d/master/COPYING"),
    ("Opus", "xiph/opus/main/COPYING"), ("libyuv (also inside CameraX)", "lemenkov/libyuv/main/LICENSE"), ("libsrtp", "cisco/libsrtp/main/LICENSE"),
    ("RNNoise", "xiph/rnnoise/main/COPYING"), ("PFFFT", "marton78/pffft/master/LICENSE.txt")]:
    out.append(sec(t, *map(get, p)))
out += [sec("BoringSSL (inside WebRTC and libsignal) — https://boringssl.googlesource.com/boringssl", "Apache License 2.0 (text at the end of this file); parts under ISC, BSD-3-Clause and MIT:\nhttps://github.com/google/boringssl/blob/main/LICENSE"),
  sec("Protocol Buffers — https://github.com/protocolbuffers/protobuf", get("protocolbuffers/protobuf/main/LICENSE")),
  sec("RE2/J — https://github.com/google/re2j", get("google/re2j/master/LICENSE")),
  sec("Animal Sniffer annotations — https://github.com/mojohaus/animal-sniffer", get("mojohaus/animal-sniffer/master/LICENSE")),
  sec("Emojibase (words for emoji search) — https://github.com/milesj/emojibase", get("milesj/emojibase/master/LICENSE")),
  sec("Unicode CLDR data (names and keywords of emoji)", get("unicode-org/cldr/main/LICENSE")),
  sec("Lucide Icons — https://lucide.dev", get("lucide-icons/lucide/main/LICENSE"))]
own = ["Onest: Copyright 2021 The Onest Project Authors (https://github.com/simpals/onest)",
  'Lora: Copyright 2011 The Lora Project Authors (https://github.com/cyrealtype/Lora-Cyrillic), with Reserved Font Name "Lora".',
  'Playfair Display: Copyright 2017 The Playfair Display Project Authors (https://github.com/clauseggers/Playfair-Display), with Reserved Font Name "Playfair Display".',
  "Oswald: Copyright 2016 The Oswald Project Authors (https://github.com/googlefonts/OswaldFont)",
  "Exo 2: Copyright 2013 The Exo 2 Project Authors (https://github.com/googlefonts/Exo-2.0)",
  'IBM Plex Mono: Copyright © 2017 IBM Corp. with Reserved Font Name "Plex"']   # рядки — з самих файлів шрифтів у res/font
o = get("simpals/onest/main/OFL.txt")
out.append(sec("Fonts — SIL Open Font License 1.1 (used unmodified)", "\n".join(own), o[o.index("This Font Software"):]))
out.append(sec("Apache License 2.0", get("GetStream/webrtc-android/main/LICENSE")))
def save(name, t): p = ROOT / "hosting" / name; p.write_text(t, "utf-8", newline="\n"); print(name, len(t) // 1024, "КБ")
save("notices.txt", "\n".join(out))
v = ver("org.signal:libsignal-android")
save("notices-signal.txt", f"Components of libsignal {v} (from https://github.com/signalapp/libsignal/tree/v{v}/acknowledgments)\n\n" + get(f"signalapp/libsignal/v{v}/acknowledgments/acknowledgments-android.md") + "\n")
save("notices-maplibre.txt", "Components of MapLibre Native for Android (from https://github.com/maplibre/maplibre-native)\n\n" + get("maplibre/maplibre-native/main/LICENSES.core.md") + "\n\n" + get("maplibre/maplibre-native/main/platform/android/LICENSE.md") + "\n")
