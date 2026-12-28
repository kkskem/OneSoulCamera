from pathlib import Path
import subprocess

base = Path(__file__).resolve().parent
dest = base / 'build/test-classes'
dest.mkdir(parents=True, exist_ok=True)
src = base / 'src'
names = 'CameraGeometry FusionTone FusionMask ObjectLayers OcclusionMode EditHistory PhotoViewport LayerTransform CameraMemoryPolicy PoseFit LiveCatalog Composition PreviewMotion CubicSampling'.split()
names.extend(['UpdateCache', 'UpdatePolicy', 'UpdateReminder'])
tests = sorted((base / 'tests').glob('*.java'))
subprocess.run(['javac', '-encoding', 'UTF-8', '-d', dest, *[src/(name+'.java') for name in names], *tests], check=True)
for test in tests:
    subprocess.run(['java','-ea','-cp',dest,'com.lingying.heying.'+test.stem],check=True)
