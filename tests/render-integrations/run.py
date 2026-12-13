"""Offline Forge 47.4.10 production client. Only the output directory receives game state."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[2]
EMBEDDIUM = "embeddium-0.3.31+mc1.20.1.jar"
MODS = {
    "modernui": ["ModernUI-Forge-1.20.1-3.12.0.1-universal.jar"],
    "create-embedded": ["create-1.20.1-6.0.8.jar"],
    "create": ["create-1.20.1-6.0.8.jar", "flywheel-forge-1.20.1-1.0.6.jar"],
    "sdmcore": ["sdm-core-forge-2001.3.0.jar", "architectury-forge-9.2.14.jar"],
    "immediatelyfast": ["ImmediatelyFast-Forge-1.5.5+1.20.4.jar"],
    "embeddium": [EMBEDDIUM],
    "oculus": [EMBEDDIUM, "oculus-mc1.20.1-1.8.0.jar"],
}


def forge_args(profile, directory):
    version = json.loads(profile.read_text(encoding="utf-8-sig"))
    game = version["arguments"]["game"]
    if game[game.index("--fml.forgeVersion") + 1] != "47.4.10" or version["assetIndex"]["id"] != "5":
        raise ValueError("Expected a merged Minecraft 1.20.1 Forge 47.4.10 version JSON")
    minecraft = profile.parents[2]
    libraries = minecraft / "libraries"
    paths = []
    for lib in version["libraries"]:
        name = lib["name"]
        if "natives-" in name and not name.endswith(":natives-windows"):
            continue
        if name.startswith("ca.weblite:") or ":linux-" in name:
            continue
        artifact = lib["downloads"]["artifact"]
        path = libraries / artifact["path"]
        if not path.is_relative_to(libraries) or ".." in path.parts or not path.is_file():
            raise FileNotFoundError(path)
        paths.append(path.as_posix())
    bootstrap = [p for p in paths if Path(p).name.startswith(
        ("bootstraplauncher-", "securejarhandler-", "asm-", "JarJarFileSystems-"))]
    return [
        "-Xmx4G", "-Dfile.encoding=UTF-8", "-Djava.net.preferIPv6Addresses=system",
        "-DignoreList=bootstraplauncher,securejarhandler,asm,JarJarFileSystems,client-extra,"
        "fmlcore,javafmllanguage,lowcodelanguage,mclanguage,forge-",
        "-DmergeModules=jna-5.10.0.jar,jna-platform-5.10.0.jar",
        "-DlibraryDirectory=" + libraries.as_posix(),
        "-p", os.pathsep.join(bootstrap), "--add-modules", "ALL-MODULE-PATH",
        "--add-opens", "java.base/java.util.jar=cpw.mods.securejarhandler",
        "--add-opens", "java.base/java.lang.invoke=cpw.mods.securejarhandler",
        "--add-exports", "java.base/sun.security.util=cpw.mods.securejarhandler",
        "--add-exports", "jdk.naming.dns/com.sun.jndi.dns=java.naming",
        "-cp", os.pathsep.join(paths), "cpw.mods.bootstraplauncher.BootstrapLauncher",
        "--username", "Baseline", "--version", "1.20.1", "--gameDir", directory.as_posix(),
        "--assetsDir", (minecraft / "assets").as_posix(), "--assetIndex", "5",
        "--accessToken", "0", "--launchTarget", "forgeclient", "--fml.forgeVersion", "47.4.10",
        "--fml.mcVersion", "1.20.1", "--fml.forgeGroup", "net.minecraftforge",
        "--fml.mcpVersion", "20230612.114412", "--width", "960", "--height", "540",
    ]


def launch(options, case):
    directory = ROOT / "run/render-integrations" / options.run / options.backend / case
    mods = directory / "mods"
    directory.mkdir(parents=True, exist_ok=False)
    mods.mkdir()
    release, = (ROOT / "build/release").glob("*.jar")
    files = [release, *(ROOT / "libs" / name for name in MODS[case])]
    if not options.manual:
        files.append(ROOT / "build/reobfIntegrationJar/output.jar")
    hashes = {}
    for jar in files:
        target = mods / ("integration-probe.jar" if jar.name == "output.jar" else jar.name)
        shutil.copyfile(jar, target)
        hashes[target.name] = hashlib.sha256(target.read_bytes()).hexdigest()
    (directory / "jars.json").write_text(json.dumps(hashes, indent=2), encoding="utf-8")
    (directory / "config").mkdir()
    if case.startswith("create") and options.ordinary:
        (directory / "config/flywheel-client.toml").write_text('backend = "flywheel:off"\n', encoding="utf-8")
    (directory / "config/vulkanmod_backend.properties").write_text("backend=" + options.backend, encoding="utf-8")
    if case not in {"modernui", "sdmcore"}:
        shutil.copytree(ROOT / "run/render-baseline/part1/prepare/saves/Baseline",
                        directory / "saves/Baseline", ignore=shutil.ignore_patterns("session.lock"))
    (directory / "config/vulkanmod_settings.json").write_text(json.dumps({"device": options.device}), encoding="utf-8")
    (directory / "options.txt").write_text(
        "version:3465\nonboardAccessibility:false\npauseOnLostFocus:false\ntutorialStep:none\n"
        "renderDistance:6\nsimulationDistance:5\nguiScale:2\nenableVsync:false\nmaxFps:120\nlang:en_us\n",
        encoding="utf-8")
    args = ["-Dvulkanmod.backend=" + options.backend, "-Dvulkanmod.glRedirect.diagnostics=true",
            "-Dvulkanmod.validation=" + str(options.backend == "vulkan").lower(),
            "-Dvulkanmod.integrationCase=" + case.split("-")[0]]
    if options.native_bridge and case == "modernui":
        args.append("-Dvulkanmod.modernUiBridge=true")
    if options.redirect_disabled:
        args.append("-Dvulkanmod.glRedirect.disabled=true")
    args.extend(forge_args(options.profile.resolve(), directory))
    (directory / "client.args").write_text("\n".join(json.dumps(a, ensure_ascii=False) for a in args), encoding="utf-8")
    java = Path(os.environ["JAVA_HOME"]) / "bin/java.exe"
    print("Launching", directory, flush=True)
    for attempt in range(2):
        with (directory / "client.log").open("wb") as log:
            try:
                result = subprocess.run([java, "@client.args"], cwd=directory, stdout=log, stderr=subprocess.STDOUT,
                                        timeout=options.timeout)
            except subprocess.TimeoutExpired:
                print(case, "timeout", flush=True)
                return False
        restart = (directory / "restart").exists()
        if attempt or result.returncode or not restart:
            break
        (directory / "client.log").rename(directory / "before-restart.log")
    print(case, "exit", result.returncode, flush=True)
    return result.returncode == 0 and (options.manual or (directory / "capture.json").is_file())


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--profile", required=True, type=Path)
    parser.add_argument("--run", required=True)
    parser.add_argument("--backend", choices=["vulkan", "opengl"], default="vulkan")
    parser.add_argument("--device", type=int, default=0)
    parser.add_argument("--timeout", type=int, default=180)
    parser.add_argument("--native-bridge", action="store_true")
    parser.add_argument("--redirect-disabled", action="store_true")
    parser.add_argument("--manual", action="store_true")
    parser.add_argument("--ordinary", action="store_true", help="Request Flywheel's ordinary renderer control")
    parser.add_argument("cases", nargs="+", choices=MODS)
    opts = parser.parse_args()
    if not opts.run.replace("-", "").replace("_", "").isalnum():
        parser.error("Use a fresh run name")
    sys.exit(0 if all([launch(opts, case) for case in opts.cases]) else 1)
