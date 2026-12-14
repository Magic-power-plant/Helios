"""Compare production clients. Requires Pillow. Keep full differences alongside ROI measurements."""
import argparse
import json
import re
from pathlib import Path

from PIL import Image, ImageChops


def require(condition, message):
    if not condition:
        raise ValueError(message)


def read(path):
    return json.loads(path.read_text(encoding="utf-8"))


def title_labels(image):
    # The first two buttons have white text over grey. Ignore the animated panorama and random splash.
    labels = image.crop((410, 238, 550, 310))
    r, g, b = labels.split()
    return ImageChops.darker(ImageChops.darker(r, g), b).point(lambda value: 255 if value >= 200 else 0)


def compare(case, stage, reference, result):
    expected = Image.open(reference / (stage + ".png")).convert("RGB")
    actual = Image.open(result / (stage + ".png")).convert("RGB")
    size = (1040, 600) if stage == "resized" else (960, 540)
    require(actual.size == expected.size == size, stage + " size mismatch")
    diff = ImageChops.difference(expected, actual)
    diff.save(result / (stage + "-diff.png"))
    if stage == "after":
        require(actual.getcolors(32) is None, "empty frame after close")
        if case == "modernui":
            mask = title_labels(expected)
            white = mask.histogram()[255]
            changed = ImageChops.difference(mask, title_labels(actual)).histogram()[255]
            require(white > 100 and changed < white * .1, f"title text mismatch {changed}/{white} white pixels")
            return {"whiteLabelPixels": white, "labelMismatch": changed}
        return {}
    if case == "sdmcore":
        diff = diff.crop((0, 0, 560, 320))
        clip = actual.crop((580, 20, 700, 90))
        green = (0, 255, 0)
        inside = clip.crop((20, 20, 80, 50))
        require(inside.getcolors(1) == [(1800, green)] and (1800, green) in clip.getcolors(8400),
                "expected exactly the 60x30 ImGui clip rectangle")
    if case.startswith("create"):
        x, y = size[0] // 2, size[1] // 2
        region = (x - 120, y - 110, x + 120, y + 125)
        # Compare the dark wheel silhouette independently of sky and cloud colors.
        def silhouette(image):
            return image.crop(region).convert("L").point(lambda v: 255 if v < 120 else 0)
        mask = silhouette(expected)
        changed = ImageChops.difference(mask, silhouette(actual)).histogram()[255]
        require(mask.histogram()[255] > 20000 and changed < 1200, f"{stage} wheel mismatch {changed}")
        return {"wheelMaskMismatch": changed}
    r, g, b = diff.split()
    histogram = ImageChops.lighter(r, ImageChops.lighter(g, b)).histogram()
    over = sum(histogram[9:])
    require(over < diff.width * diff.height * .02, f"{stage} image mismatch {over}")
    return {"different": sum(histogram[1:]), "over8": over}


def verify(root, case, ordinary=False, native_bridge=False, redirect_disabled=False, reference_root=None):
    result = root / "vulkan" / case
    data = read(result / "capture.json")
    log = (result / "client.log").read_text(encoding="utf-8", errors="replace")
    require(data["vulkan"] and case.split("-")[0] in data["mods"], "backend or mod mismatch")
    require(re.search(r"VULKANMOD_VALIDATION_FINAL warnings=\d+ errors=0\b", log), "validation")
    native = native_bridge and case == "modernui"
    require(("Modern UI offscreen context:" in log) == native, "unexpected context policy")
    for flag in ("VULKANMOD_FINAL_VMA_CENSUS buffers=0 images=0",
                 "liveTrampolines=0 livePinnedStrings=0 callbackFaults=0", "nativeBridge=" + str(native).lower()):
        require(flag in log, flag)
    for fault in ("GL_COMPAT_ERROR", "Falling back", "VULKANMOD_CRASH_CAUSE"):
        require(fault not in log, fault)
    if case in {"embeddium", "immediatelyfast", "oculus"}:
        if case == "embeddium":
            require(data.get("framerateLimit") == 90, "Embeddium framerate limit sync")
        restart = result / "before-restart.log"
        if redirect_disabled and case == "embeddium":
            first = restart.read_text(encoding="utf-8", errors="replace")
            require("VULKANMOD_GL_REDIRECT_SCAN disabled" in first and "vulkanBackend=false" in first
                    and "nextVulkan=true" in first and "embeddiumRestart=true" in first, "late selection")
            require("VULKANMOD_GL_REDIRECT_SCAN disabled" in log and "embeddiumRestart=false" in log,
                    "second launch")
        else:
            require(not restart.exists(), "unexpected restart")
        for stage in ("initial", "resized", "reloaded", "after"):
            require(data[stage]["screen"] == "world" and data[stage]["context"] == 0, stage)
            require(Image.open(result / (stage + ".png")).getcolors(32) is None, "empty world")
        print(case, "Vulkan world only")
        return
    if case.startswith("create"):
        version = "1.0.5" if case == "create-embedded" else "1.0.6"
        require(data["mods"]["flywheel"] == version, "selected Flywheel version")
        for rule in ("layout", "creation"):
            require("flywheel." + rule + "=Decision[mode=ENABLED" in log, "missing patch " + rule)
        for stage in ("initial", "resized", "reloaded", "after", "nether"):
            state = data[stage]
            require(state["frame"] > 0 and state["context"] == 0, stage + " world context")
            present = stage != "after"
            require(state["wheelPresent"] == present, stage + " wheel lifecycle")
            require(state["ordinaryEntries"] == int(ordinary and present), stage + " wheel registration")
            require(state["dimension"] == ("minecraft:the_nether" if stage == "nether" else "minecraft:overworld"),
                    stage + " dimension")
            if present and not ordinary:
                require(state["levelBytes"] == 128 and state["dimensionWord"] == int(stage == "nether"),
                        stage + " level uniform upload")
            expected = "flywheel:off" if ordinary else "flywheel:instancing"
            require(data[stage]["backend"] == expected, "expected " + expected)
        if ordinary:
            require(data["reloaded"]["programs"]["vkDraws"] == 0, "unexpected instancing draws")
            print(case, version, "flywheel:off")
            return
    reference = (reference_root or root) / "opengl" / case
    require(not read(reference / "capture.json")["vulkan"], "expected OpenGL control")
    require(read(reference / "jars.json") == read(result / "jars.json"), "JAR hashes differ")
    if case == "modernui":
        require(data["composites"] > 0 and (data["readbacks"] > 0) == native, "surface transfer")
        if not native:
            require(data["reloaded"]["programs"]["vkDraws"] > 0, "no Arc3D drawing")
    elif case == "sdmcore":
        stats = data["imgui"]
        require(stats["lists"] > stats["frames"] and stats["fontUploads"] >= 1 and
                stats["offsetDraws"] > 0 and stats["scissoredDraws"] > 0, "incomplete ImGui draw coverage")
    else:
        require(data["reloaded"]["programs"]["vkDraws"] > data["resized"]["programs"]["vkDraws"] > 0,
                "no Flywheel drawing")
    frames = 0
    report = {}
    for stage in ("initial", "resized", "reloaded", "after"):
        state = data[stage]
        require(state["context"] == 0 and state["frame"] > frames, stage + " invalid context or frame")
        frames = state["frame"]
        report[stage] = compare(case, stage, reference, result)
    (result / "pixels.json").write_text(json.dumps(report, indent=2), encoding="utf-8")
    print(case, report)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("root", type=Path)
    parser.add_argument("cases", nargs="+", choices=["modernui", "sdmcore", "create", "create-embedded", "embeddium", "immediatelyfast", "oculus"])
    parser.add_argument("--ordinary", action="store_true")
    parser.add_argument("--native-bridge", action="store_true")
    parser.add_argument("--redirect-disabled", action="store_true")
    parser.add_argument("--reference-root", type=Path)
    options = parser.parse_args()
    for scenario in options.cases:
        verify(options.root, scenario, options.ordinary, options.native_bridge,
               options.redirect_disabled, options.reference_root)
