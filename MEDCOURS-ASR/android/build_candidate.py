"""Explicit, local-only preflight/build; no downloads, installs or CI dispatch."""
import argparse, hashlib, io, json, os, shutil, subprocess, sys, zipfile
from pathlib import Path

VERSION = '2.0.3'
AAR_SHA = '4c766e2e74c9d33d595338c21fe3b305c73ba45d47e96a235675c33142a2ec50'
ROOT = Path(__file__).resolve().parent
CLASSES = ('OfflineRecognizer', 'OfflineStream', 'OfflineCanaryModelConfig', 'OfflineModelConfig', 'OfflineRecognizerConfig')


def sha256(path):
    h = hashlib.sha256()
    with path.open('rb') as f:
        for b in iter(lambda: f.read(65536), b''): h.update(b)
    return h.hexdigest()


def inspect_aar(path, expected=AAR_SHA):
    if not path.is_file() or not 0 < path.stat().st_size <= 150 * 1024**2:
        raise ValueError('AAR missing or too large')
    if sha256(path) != expected: raise ValueError('AAR SHA-256 mismatch')
    with zipfile.ZipFile(path) as z:
        names = z.namelist()
        if len(set(names)) != len(names): raise ValueError('duplicate AAR members')
        if 'jni/arm64-v8a/libsherpa-onnx-jni.so' not in names: raise ValueError('ARM64 JNI missing')
        info = z.getinfo('classes.jar')
        if info.file_size > 32 * 1024**2: raise ValueError('classes.jar too large')
        with zipfile.ZipFile(io.BytesIO(z.read(info))) as jar:
            for name in CLASSES:
                if f'com/k2fsa/sherpa/onnx/{name}.class' not in jar.namelist(): raise ValueError(f'Kotlin API missing: {name}')
    return expected


def tools_status():
    home = os.getenv('ANDROID_HOME') or os.getenv('ANDROID_SDK_ROOT')
    sdk = Path(home) if home else None
    if sdk is None and os.name == 'nt' and os.getenv('LOCALAPPDATA'):
        sdk = Path(os.environ['LOCALAPPDATA']) / 'Android' / 'Sdk'
    java = shutil.which('java'); gradle = shutil.which('gradle')
    jar = sdk / 'platforms/android-35/android.jar' if sdk else None
    return {'java': java, 'gradle': gradle, 'android_35': str(jar) if jar and jar.is_file() else None}


def main(argv=None):
    p = argparse.ArgumentParser(); p.add_argument('--build', action='store_true'); args = p.parse_args(argv)
    status = tools_status()
    try: status['aar_sha256'] = inspect_aar(ROOT / 'app/libs/sherpa-onnx.aar')
    except (OSError, ValueError, KeyError, zipfile.BadZipFile) as e: status['aar_error'] = str(e)
    ready = all(status.get(k) for k in ('java', 'gradle', 'android_35', 'aar_sha256'))
    print(json.dumps({'status': status, 'ready': ready}, indent=2), flush=True)
    if not ready: return 2
    if not args.build: return 0
    # Preserve a prior APK; it is not accepted as evidence of a new build.
    apk = ROOT / 'app/build/outputs/apk/debug/app-debug.apk'
    if apk.exists():
        old_hash = sha256(apk); backup = ROOT / 'medcours-local-backups' / (old_hash + '.apk')
        backup.parent.mkdir(exist_ok=True)
        if not backup.exists(): shutil.copyfile(apk, backup)
        if sha256(backup) != old_hash: raise ValueError('old APK backup mismatch')
    before = apk.stat().st_mtime_ns if apk.exists() else None
    result = subprocess.run([status['gradle'], ':app:assembleDebug', '-PsherpaSha256='+AAR_SHA, '--no-daemon', '--max-workers=2', '--rerun-tasks'], cwd=ROOT)
    if result.returncode or not apk.is_file() or apk.stat().st_mtime_ns == before: return 3
    with zipfile.ZipFile(apk) as z:
        names = z.namelist()
        if 'AndroidManifest.xml' not in names or 'classes.dex' not in names or 'lib/arm64-v8a/libsherpa-onnx-jni.so' not in names: return 4
        if any(n.startswith('lib/') and not n.startswith('lib/arm64-v8a/') for n in names): return 4
    print(json.dumps({'apk': str(apk), 'sha256': sha256(apk), 'bytes': apk.stat().st_size, 'qualification': 'BUILT_ONLY_SIGNATURE_MANIFEST_AND_DEVICE_TESTS_REQUIRED'}, indent=2))
    return 0

if __name__ == '__main__': sys.exit(main())
