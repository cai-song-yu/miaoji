"""Workspace maintenance for the Windows Android project."""
import argparse
from datetime import datetime
from hashlib import file_digest
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
from zipfile import ZipFile, ZIP_DEFLATED

ROOT = Path(__file__).resolve().parents[1]
ANDROID = ROOT / "miaoji"
OUTPUT = ROOT / "output/喵计-苹果风格"
BUILD = ANDROID / "app/build/outputs/apk/debug"
EXCLUDE = {"build", ".idea", ".gradle", ".git", ".kotlin", "__pycache__", ".cxx",
           "local.properties", "key.properties", "keystore.properties", "settings.local.json"}


def version():
    config = (ANDROID / "app/build.gradle.kts").read_text(encoding="utf-8")
    name = re.search(r'^\s*versionName\s*=\s*"([\w.-]+)"', config, re.M)
    code = re.search(r"^\s*versionCode\s*=\s*(\d+)", config, re.M)
    if not name or not code:
        raise ValueError("请检查 app/build.gradle.kts 中的版本号。")
    return name[1], int(code[1])


def sources():
    for base in (ROOT, ANDROID, ANDROID / "app"):
        for f in base.iterdir():
            if f.name in (".gitignore", "gradlew") or f.suffix in (".bat", ".md", ".kts") or f.name == "gradle.properties":
                yield f
    for folder in ("miaoji/app/src", "miaoji/gradle", "miaoji/design", "web", "docs",
                   "scripts", "tests", "design", "archive", "evidence", ".claude"):
        for base, dirs, files in os.walk(ROOT / folder):
            dirs[:] = [d for d in dirs if d not in EXCLUDE and not d.startswith(".env")]
            for name in files:
                f = Path(base) / name
                if (name not in EXCLUDE and not name.startswith(".env")
                        and f.suffix.lower() not in {".apk", ".aab", ".log", ".zip", ".pyc",
                            ".keystore", ".jks", ".p12", ".pem", ".key", ".db", ".sqlite"}):
                    yield f
    yield ROOT / "backups/README.md"


def backup():
    name, _ = version()
    dest = ROOT / "backups" / f"miaoji-{name}-{datetime.now():%Y%m%d-%H%M%S-%f}.zip"
    dest.parent.mkdir(exist_ok=True)
    files = sorted(f for f in sources() if f.is_file() and f.resolve().is_relative_to(ROOT))
    for required in ("miaoji/app/src/main/AndroidManifest.xml", "miaoji/gradle/wrapper/gradle-wrapper.jar",
                     "miaoji/gradlew.bat", "web/index.html", "scripts/project.py"):
        if ROOT / required not in files:
            raise ValueError(f"缺少 {required}，备份已中止。")
    temp = dest.with_suffix(".partial")
    with ZipFile(temp, "x", ZIP_DEFLATED) as z:
        for f in files:
            z.write(f, f.relative_to(ROOT).as_posix())
    with ZipFile(temp) as z:
        for f in files:
            if z.read(f.relative_to(ROOT).as_posix()) != f.read_bytes():
                raise ValueError(f"备份校验失败 {f}")
    temp.rename(dest)
    print(f"备份完成，已核对 {len(files)} 个文件。\n{dest}", flush=True)
    return dest


def digest(path):
    with path.open("rb") as f:
        return file_digest(f, "sha256").hexdigest()


def android_env():
    env = os.environ.copy()
    jbr = Path(env.get("ProgramFiles", "C:/Program Files")) / "Android/Android Studio/jbr"
    if (jbr / "bin/java.exe").is_file():
        env["JAVA_HOME"] = str(jbr)
    sdk = env.get("ANDROID_HOME") or env.get("ANDROID_SDK_ROOT")
    local = ANDROID / "local.properties"
    if not sdk and local.exists():
        prop = re.search(r"^sdk\.dir=(.+)$", local.read_text(encoding="utf-8"), re.M)
        if prop:
            sdk = prop[1].strip().replace("\\:", ":").replace("\\\\", "\\")
    env["ANDROID_HOME"] = sdk or str(Path(env["LOCALAPPDATA"]) / "Android/Sdk")
    return env


def gradle(env, project, *tasks):
    mode = [] if env.get("MIAOJI_ONLINE") == "1" else ["--offline"]
    subprocess.run([str(ANDROID / "gradlew.bat"), "--console=plain", "--max-workers=2",
                    *mode, *tasks], cwd=project, env=env, check=True)


def verify(env):
    name, code = version()
    meta = json.loads((BUILD / "output-metadata.json").read_text(encoding="utf-8"))
    apk = BUILD / "app-debug.apk"
    row, = meta["elements"]
    if (meta["applicationId"], meta["variantName"], row["versionName"], row["versionCode"], row["outputFile"]) != (
            "com.example.miaoji", "debug", name, code, apk.name):
        raise ValueError("构建信息与喵计项目或版本号不一致。")
    jars = sorted(Path(env["ANDROID_HOME"]).glob("build-tools/*/lib/apksigner.jar"))
    if not jars:
        raise ValueError("找不到 Android SDK Build Tools 中的 apksigner.jar。")
    java = str(Path(env["JAVA_HOME"]) / "bin/java.exe") if env.get("JAVA_HOME") else "java"
    result = subprocess.check_output([java, "-jar", str(jars[-1]), "verify", "--print-certs", str(apk)], env=env)
    # Public certificate fingerprint of the distributed 0.5.5 and 0.5.6 debug packages.
    if b"35f0c5b88753ba651d664d66ef2a2a0d5239c6e0452dfcfaa28c51bf1c995f2d" not in result:
        raise ValueError("签名与 0.5.6 不同，无法直接覆盖安装。请检查原调试签名。")
    print(f"喵计 {name} ({code}) 签名和版本检查通过。")
    return apk, OUTPUT / f"喵计-{name}.apk"


def export(apk, dest):
    dest.parent.mkdir(parents=True, exist_ok=True)
    sha = digest(apk)
    if dest.exists() and digest(dest) != sha:
        dest = dest.with_stem(f"{dest.stem}-{datetime.now():%Y%m%d-%H%M%S-%f}")
    if not dest.exists():
        with apk.open("rb") as src, dest.open("xb") as out:
            shutil.copyfileobj(src, out)
    if digest(dest) != sha:
        raise ValueError("成品文件校验失败。")
    print(f"APK 已就绪\n{dest}\nSHA-256  {sha}")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("task", choices=["backup", "test", "pack", "verify"])
    args = parser.parse_args()
    if args.task == "backup":
        backup()
        return
    env = android_env()
    if args.task == "test":
        gradle(env, ANDROID, ":app:testDebugUnitTest")
        gradle(env, ROOT / "tests/native", "testDebugUnitTest")
    elif args.task == "verify":
        apk, dest = verify(env)
        print("构建目录 SHA-256", digest(apk))
        if dest.exists():
            print("原有成品 SHA-256", digest(dest))
    elif args.task == "pack":
        backup()
        gradle(env, ANDROID, ":app:testDebugUnitTest", ":app:assembleDebug")
        export(*verify(env))


if __name__ == "__main__":
    try:
        main()
    except (OSError, ValueError, subprocess.CalledProcessError) as error:
        sys.exit(f"操作失败，{error}")
