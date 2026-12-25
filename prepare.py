"""Restore resources from a published APK. Never run code from the APK."""
from pathlib import Path
from zipfile import ZipFile
from urllib.request import urlopen
from tempfile import TemporaryDirectory
import argparse
import hashlib
import shutil

ROOT = Path(__file__).resolve().parent
BASE = 'https://github.com/kkskem/OneSoulCamera/releases/download/v1.3.0/'
APK = {
    'lite': ('OneSoulCamera-Lite-1.3.0.apk', '363c7cda04a101848b968f41a6684a757c7d7c9a46f02cf5004f539022ca0d95'),
    'full': ('OneSoulCamera-Full-1.3.0.apk', 'e9ebf8f169ce668493f2bb24d6427a48b65ea5bdfaebf8804f2d04b40324de5d'),
}
AAR = 'onnxruntime-android-1.22.0.aar'
MAVEN = 'https://repo.maven.apache.org/maven2/com/microsoft/onnxruntime/onnxruntime-android/1.22.0/'
AAR_SHA = '04a4617a9c797cf49225595e45b5546081cb34c86ac817581141577d3b7dbfe2'


def verify(file, expected):
    digest = hashlib.sha256()
    with file.open('rb') as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b''):
            digest.update(chunk)
    if digest.hexdigest() != expected:
        raise SystemExit(f'SHA-256 不匹配，已停止。请重新获取 {file.name}')


def download(url, target, expected):
    target.parent.mkdir(parents=True, exist_ok=True)
    if not target.exists():
        print(f'获取 {url}')
        with TemporaryDirectory(dir=target.parent) as temp:
            part = Path(temp)/target.name
            with urlopen(url, timeout=120) as src, part.open('wb') as out:
                shutil.copyfileobj(src, out)
            verify(part, expected)
            part.replace(target)
    else:
        verify(target, expected)


def main():
    parser = argparse.ArgumentParser(description='准备一个魂儿相机的非代码资源，已有文件保持原样')
    parser.add_argument('--edition', choices=APK, default='lite')
    parser.add_argument('--apk', type=Path, help='已下载的对应版本 APK')
    args = parser.parse_args()
    name, expected = APK[args.edition]
    apk = args.apk or ROOT/'build'/'downloads'/name
    if args.apk:
        verify(apk, expected)
    else:
        download(BASE+name, apk, expected)
    with ZipFile(apk) as z:
        for entry in z.infolist():
            path = Path(entry.filename)
            if len(path.parts)!=3 or path.parts[0]!='assets' or path.parts[1] not in (
                    'characters','preview','ui','depth','segment') or path.suffix not in (
                    '.png','.txt','.md','.onnx'):
                continue
            dest = ROOT/path
            if not dest.exists():
                dest.parent.mkdir(parents=True, exist_ok=True)
                dest.write_bytes(z.read(entry))
    if args.edition=='full':
        download(MAVEN+AAR, ROOT/'vendor'/AAR, AAR_SHA)
    print('资源已准备好，保留了本地已存在的文件。')


if __name__ == '__main__':
    main()
