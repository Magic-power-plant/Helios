"""Compile REAL depth API and run CPU-only tests, never Gradle/native GPU or downloads."""
from pathlib import Path
import subprocess
import uuid

ROOT = Path(__file__).resolve().parents[2]
OUT = ROOT / 'build' / 'gl-depth-tests' / ('run-' + uuid.uuid4().hex)
paths = sorted(str(path) for path in (ROOT / 'tests/gl-depth/stubs').rglob('*.java'))
classes = OUT / 'classes'
classes.mkdir(parents=True)
source = ROOT / 'src/main/java/net/vulkanmod/integration/opengl/GlDepthReadback.java'
test = Path(__file__).with_name('GlDepthConversionTest.java')
subprocess.run(['javac', '--release', '17', '-encoding', 'UTF-8', '-d', str(classes), *paths, str(source), str(test)], check=True)
subprocess.run(['java', '-ea', '-cp', str(classes), 'net.vulkanmod.integration.opengl.GlDepthConversionTest'], check=True)
print('CPU-only output:', OUT)
