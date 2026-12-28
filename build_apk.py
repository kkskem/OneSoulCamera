#!/usr/bin/env python3
"""Build the self-contained Java Android project with the standard Android SDK tools."""
from __future__ import annotations

import argparse
import hashlib
import os
from pathlib import Path
import shutil
import subprocess
import secrets
import xml.etree.ElementTree as ET
from zipfile import ZIP_DEFLATED, ZipFile

PROJECT = Path(__file__).resolve().parent
ANDROID_NS = '{http://schemas.android.com/apk/res/android}'


def run(*args: object) -> None:
    subprocess.run([str(arg) for arg in args], cwd=PROJECT, check=True)


def java_bin(name: str) -> str:
    java_home = os.environ.get('JAVA_HOME')
    if java_home:
        path = Path(java_home) / 'bin' / (name + ('.exe' if os.name == 'nt' else ''))
        if path.is_file():
            return str(path)
    path = shutil.which(name)
    if not path:
        raise SystemExit(f'找不到 {name}，请安装 JDK 并设置 PATH 或 JAVA_HOME。')
    return path


def main() -> None:
    parser = argparse.ArgumentParser(description='一个魂儿相机 APK 构建工具')
    bundled = PROJECT / 'sdk'
    default_sdk = os.environ.get('ANDROID_SDK_ROOT') or os.environ.get('ANDROID_HOME') or (bundled if bundled.is_dir() else None)
    parser.add_argument('--sdk', type=Path, default=default_sdk, help='Android SDK 根目录')
    parser.add_argument('--build-tools', default='34.0.0')
    parser.add_argument('--platform', default='android-35')
    parser.add_argument('--signing-dir', type=Path, default=None)
    parser.add_argument('--edition', choices=['lite','full'], default='lite')
    parser.add_argument('--alias', default='onesoul-dev', help='签名别名')
    parser.add_argument('--trial', action='store_true', help='独立安装，保留正式版应用及其私有数据')
    args = parser.parse_args()
    lite = args.edition == 'lite'
    label = 'Lite' if lite else 'Full'

    if args.sdk is None:
        parser.error('请安装 Windows Android SDK 后使用 --sdk 指定目录，或在 WSL/Linux 下使用包内 SDK。')
    sdk = args.sdk.resolve()
    bt = sdk / 'build-tools' / args.build_tools
    platform = sdk / 'platforms' / args.platform / 'android.jar'
    if not bt.is_dir() and (sdk / 'android-14').is_dir():
        bt = sdk / 'android-14'
    if not platform.is_file():
        platform = sdk / args.platform / 'android.jar'
    ext = '.exe' if os.name == 'nt' else ''
    aapt = bt / ('aapt2' + ext)
    align = bt / ('zipalign' + ext)
    d8 = bt / 'lib' / 'd8.jar'
    signer = bt / 'lib' / 'apksigner.jar'
    signing = args.signing_dir.resolve() if args.signing_dir else PROJECT / 'signing'
    keystore, password = signing / 'debug.jks', signing / 'password'
    aar = PROJECT / 'vendor/onnxruntime-android-1.22.0.aar'
    required_files = [aapt, align, d8, signer, platform, PROJECT / 'assets/characters/live02.png']
    if not lite:
        required_files.extend([aar, PROJECT/'assets/depth/model.onnx', PROJECT/'assets/segment/encoder.onnx',
                               PROJECT/'assets/segment/decoder.onnx'])
    # Check that all 22 new assets are available. Do not silently ship
    # a partial library if someone prepared only the old v1.3.0 assets.
    for prefix, count in [('n', 6), ('j', 6), ('b', 6), ('g', 4)]:
        for idx in range(1, count+1):
            for subdir in ('characters', 'preview'):
                required_files.append(PROJECT / 'assets' / subdir / f'{prefix}{idx:02}.png')
    if args.signing_dir:
        required_files.extend([keystore,password])
    for required in required_files:
        if not required.is_file():
            raise SystemExit(f'构建依赖缺失：{required}。资源需先运行 prepare.py，详见 README.md。')
    java, javac = java_bin('java'), java_bin('javac')
    if not args.signing_dir and not keystore.exists() and not password.exists():
        signing.mkdir(exist_ok=True)
        password.write_text(secrets.token_hex(24),encoding='ascii')
        run(java_bin('keytool'), '-genkeypair','-keystore',keystore,'-alias',args.alias,
            '-storetype','PKCS12','-keyalg','RSA','-keysize','3072','-validity','10000',
            '-dname','CN=OneSoulCamera Local Development','-storepass:file',password)
    if not (keystore.is_file() and password.is_file()):
        raise SystemExit('请检查签名目录中的 debug.jks 和 password 文件。')
    manifest = PROJECT / 'AndroidManifest.xml'
    document = ET.parse(manifest).getroot()
    version = document.attrib[ANDROID_NS + 'versionName']
    sdk_node = document.find('uses-sdk')
    minimum_sdk = sdk_node.attrib.get(ANDROID_NS + 'minSdkVersion', '29') if sdk_node is not None else '29'
    build, dist = PROJECT / 'build' / args.edition, PROJECT / 'dist'
    classes, dex = build / 'classes', build / 'dex'
    for folder in (classes, dex):
        if folder.exists():
            shutil.rmtree(folder)
        folder.mkdir(parents=True)
    dist.mkdir(exist_ok=True)
    if lite:
        document.set('package','com.lingying.heying.lite')
        document.find('application').set(ANDROID_NS+'label','一个魂儿相机·轻量版')
        document.find('application/activity').set(ANDROID_NS+'name','com.lingying.heying.LiteActivity')
    if args.trial:
        document.set('package', document.get('package') + '.trial')
        document.find('application').set(ANDROID_NS+'label', '一个魂儿·轻量测试' if lite else '一个魂儿·完整测试')
        label += '-Trial'
    document.find('application/provider').set(ANDROID_NS+'authorities', document.get('package')+'.updates')
    ET.register_namespace('android',ANDROID_NS[1:-1])
    manifest = build / 'AndroidManifest.xml'
    ET.ElementTree(document).write(manifest,encoding='utf-8',xml_declaration=True)
    for folder,name in [('drawable','icon.png'),('values','styles.xml')]:
        target = build/'res'/folder
        target.mkdir(parents=True,exist_ok=True)
        shutil.copyfile(PROJECT/name,target/name)
    resources = build / 'resources.zip'
    unsigned, aligned = build / 'unsigned.apk', build / 'aligned.apk'
    run(aapt, 'compile', '--dir', build / 'res', '-o', resources)
    run(aapt, 'link', '-I', platform, '--manifest', manifest, '-o', unsigned, resources)
    ort = build / 'ort'
    jars = []
    if not lite:
        if ort.exists():
            shutil.rmtree(ort)
        with ZipFile(aar) as archive:
            for name in archive.namelist():
                if name == 'classes.jar' or (name.startswith('jni/') and name.endswith('.so')):
                    archive.extract(name, ort)
        jars.append(ort / 'classes.jar')
    shared = {'CameraActivity','CameraGeometry','CameraMemoryPolicy','CameraUi',
              'AppUpdater','UpdateFeed','UpdatePolicy','UpdateCache','UpdateProvider','UpdateApk','UpdateReminder',
              'LayerTransform','LiveCatalog','OverlayView','PoseFit','FusionMask','Composition','ExportLayers','CubicSampling'}
    sources = [f for f in sorted((PROJECT/'src').glob('*.java'))
               if (f.stem in shared or f.stem=='LiteActivity') and lite
               or (not lite and f.stem!='LiteActivity')]
    cp = os.pathsep.join(map(str,[platform,*jars]))
    run(javac, '-source','8','-target','8','-encoding','UTF-8','-classpath',cp,'-d',classes,*sources)
    compiled = sorted(classes.rglob('*.class'))
    run(java,'-Xmx2G','-cp',d8,'com.android.tools.r8.D8','--lib',platform,'--min-api',minimum_sdk,
        '--output',dex,*compiled,*jars)
    linked = build / 'linked.apk'
    unsigned.replace(linked)
    with ZipFile(linked) as input_apk, ZipFile(unsigned,'w',ZIP_DEFLATED,compresslevel=2) as archive:
        for entry in input_apk.infolist():
            archive.writestr(entry.filename,input_apk.read(entry),compress_type=entry.compress_type)
        folders = ['ui','characters','preview']
        if not lite:
            folders.extend(['depth','segment'])
        for folder in folders:
            for file in sorted((PROJECT/'assets'/folder).iterdir()):
                if file.is_file() and file.suffix.lower() in ('.png','.onnx','.md','.txt'):
                    archive.write(file,'assets/'+folder+'/'+file.name)
        for file in ([] if lite else sorted((ort / 'jni').glob('*/*.so'))):
            archive.write(file, f'lib/{file.parent.name}/{file.name}')
        for file in sorted(dex.glob('*.dex')):
            archive.write(file, file.name)
    run(align, '-f', '-p', '4', unsigned, aligned)
    apk = dist / f'OneSoulCamera-{label}-{version}.apk'
    run(java, '-jar', signer, 'sign', '--ks', keystore, '--ks-key-alias', args.alias,
        '--ks-pass', 'file:' + str(password),
        '--v1-signing-enabled', 'false', '--v2-signing-enabled', 'true', '--v3-signing-enabled', 'true',
        '--out', apk, aligned)
    run(java, '-jar', signer, 'verify', '--verbose', '--print-certs', apk)
    run(align, '-c', '4', apk)
    sha256 = hashlib.sha256(apk.read_bytes()).hexdigest()
    (dist / (apk.name+'.sha256')).write_text(f'{sha256}  {apk.name}\n', encoding='utf-8')
    print(f'APK: {apk}')
    print(f'SHA-256: {sha256}')


if __name__ == '__main__':
    main()
