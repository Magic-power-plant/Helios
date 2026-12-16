"""Compare matching renderer experiment runs. Requires Pillow for RGB screenshot differences."""
import argparse
import json
import os
import subprocess
from pathlib import Path
from math import ceil
from statistics import mean, median

from PIL import Image, ImageChops, ImageStat


SCENES = ('PARTICLES', 'ITEMS', 'CHESTS', 'WEATHER', 'CLOUDS')


def read(path):
    return json.loads(path.read_text(encoding='utf-8-sig'))


def require(condition, message):
    if not condition:
        raise ValueError(message)


def describe(values):
    return [round(x, 6) for x in (median(values), min(values), max(values))]


def recordings(folders, scenes):
    analyzer = Path(__file__).resolve().parents[1] / 'jfr' / 'JfrAnalyzer.java'
    paths = [folder / scene / 'benchmark.jfr' for folder in folders for scene in scenes]
    java = Path(os.environ['JAVA_HOME']) / 'bin' / 'java' if os.getenv('JAVA_HOME') else 'java'
    command = [str(java), '-Dfile.encoding=UTF-8', '--add-modules', 'jdk.jfr', str(analyzer)]
    result = subprocess.check_output(command + [f'{i}={path}' for i, path in enumerate(paths)])
    return {Path(entry['file']): entry for entry in json.loads(result)['recordings']}


def measure(folder, scene, candidate, count, recording):
    capture = read(folder / scene / 'capture.json')
    trial = capture['experiment']
    profile = read(folder / f'{scene}_performance.json')
    frames = profile['frames']
    require(trial['scene'] == scene and trial['candidate'] == candidate, f'Wrong variant in {folder}/{scene}')
    require(profile['timestampCapability'] == 'available' and len(frames) == count and
            all(f['gpuComplete'] and not f['segmented'] and f['labels'].count(scene) == 1 for f in frames),
            f'Incomplete GPU data for {folder}/{scene}')
    require(capture['sampleCount'] == len(trial['stageCpuNs']) == count and capture['syncValidation'] and
            capture['jfr']['configuration'] == 'baseline-profile-v1', f'Incomplete capture for {folder}/{scene}')
    require(recording['sha256'] == capture['jfr']['sha256'], f'JFR mismatch in {folder}/{scene}')
    expected = {'PARTICLES': 3200, 'ITEMS': 800, 'CHESTS': 64}.get(scene)
    if expected:
        require(trial['work'] == count * expected, f'Unexpected workload in {folder}/{scene}')
    if candidate and scene in ('PARTICLES', 'CHESTS'):
        require(trial['hits'] > 0, f'Candidate was never used in {folder}/{scene}')

    def metric(name):
        index = profile['metrics'].index(name)
        return mean(f['counts'][index] for f in frames)

    work = metric('CLOUD_VERTICES') if scene == 'CLOUDS' else trial['work'] / count
    require(work > 0, f'No work in {folder}/{scene}')
    if scene == 'PARTICLES' and 'variant' in trial:
        packed = trial['variant'] in ('packed', 'candidate')
        require(metric('PARTICLE_PACKED') == (work if packed else 0), f'Wrong packed count in {folder}')
        require(metric('PARTICLE_CHAINED') == (0 if packed else work), f'Wrong chained count in {folder}')
    environment = {k: capture[k] for k in ('gpu', 'driver', 'java', 'resolution', 'backend', 'worldCamera', 'packs', 'mods')}
    return environment, {
        'p50Ms': capture['summary']['medianFrameMs'], 'p95Ms': capture['summary']['p95FrameMs'],
        'p99Ms': sorted(s['intervalNs'] for s in capture['samples'])[ceil(count * .99) - 1] / 1e6,
        'bytes': capture['summary']['meanAllocatedBytes'],
        'threadMs': mean(s['renderThreadCpuNs'] for s in capture['samples']) / 1e6,
        'stageMs': median(trial['stageCpuNs']) / 1e6,
        'stageP95Ms': sorted(trial['stageCpuNs'])[ceil(count * .95) - 1] / 1e6,
        'stageP99Ms': sorted(trial['stageCpuNs'])[ceil(count * .99) - 1] / 1e6,
        'gpuMs': median(f['gpuMs'][0] for f in frames),
        'gpuStageMs': median(f['gpuMs'][f['labels'].index(scene)] for f in frames),
        'gc': recording['gc']['pauseEvents'], 'gcMs': recording['gc']['pauseMs'],
        'visible': metric('VISIBLE_SECTIONS'),
        'work': work, 'hits': trial['hits'] / count, 'fallbacks': sum(profile['compatibilityFallbacks'].values())
    }


def startup(folder):
    data = read(folder / 'startup.json')
    layout = {key: {k: v for k, v in atlas.items() if k != 'elapsedNs'} for key, atlas in data['atlases'].items()}
    return layout, {'suppliers': data['suppliers'], 'tasks': data['tasks'], 'spanMs': data['spanNs'] / 1e6,
                    'blocksMs': data['atlases']['minecraft:blocks']['elapsedNs'] / 1e6,
                    'titleMs': data['titleUptimeMs']}


def compare(control, candidate):
    left, right = (read(path / 'baseline.json') for path in (control, candidate))
    only_particles = left.get('particlesOnly', False)
    require(only_particles == right.get('particlesOnly', False), 'Different scene lists')
    scenes = ('PARTICLES',) if only_particles else SCENES
    variants = ('candidate', 'reuse', 'packed') if only_particles else ('candidate',)
    require(left['rendererExperiment'] == 'control' and right['rendererExperiment'] in variants, 'Wrong variants')
    for key in ('revision', 'snapshotRun', 'frames', 'repeats', 'frameLimit', 'renderDistance', 'drivers',
                'overlayLifecycle', 'backend', 'syncValidation', 'jfr', 'terrainProfile'):
        require(left[key] == right[key], f'Incompatible runs: {key}')
    require(left['repeats'] >= 3, 'Need at least three repeats per variant')
    pairs = [(control / f'vulkan-{i}', candidate / f'vulkan-{i}') for i in range(1, left['repeats'] + 1)]
    all_runs = [folder for pair in pairs for folder in pair]
    for folder in all_runs:
        log = (folder / 'gradle.log').read_text(encoding='utf-8-sig')
        require('VULKANMOD_FINAL_VMA_CENSUS buffers=0 images=0' in log, f'Unretired resources in {folder}')
        require(any('VULKANMOD_VALIDATION_FINAL' in line and ' errors=0 ' in line for line in log.splitlines()),
                f'Validation error or missing validation summary in {folder}')
    if left['snapshotRun']:
        source = (all_runs[0] / 'save.sha256').read_text(encoding='utf-8-sig').splitlines()
        for folder in all_runs:
            require((folder / 'save.sha256').read_text(encoding='utf-8-sig').splitlines() == source,
                    f'Save changed in {folder}')
    jfr = recordings(all_runs, scenes)
    print(f"Metric | control [median, min, max] | {right['rendererExperiment']} [median, min, max]")
    for scene in ('STARTUP', *scenes):
        samples = [[], []]
        reference = None
        differences = []
        for folders in pairs:
            for index, folder in enumerate(folders):
                if scene == 'STARTUP':
                    metadata, values = startup(folder)
                else:
                    recording = jfr[folder / scene / 'benchmark.jfr']
                    variant = (left, right)[index]['rendererExperiment']
                    metadata, values = measure(folder, scene, variant == 'candidate', left['frames'], recording)
                if reference is None:
                    reference = metadata
                require(metadata == reference, f'Environment or atlas layout changed: {folder}/{scene}')
                samples[index].append(values)
            if scene != 'STARTUP':
                images = [Image.open(path / scene / 'world.png').convert('RGB') for path in folders]
                differences.append(round(mean(ImageStat.Stat(ImageChops.difference(*images)).mean), 6))
        if scene == 'WEATHER':
            require(len({row['work'] for group in samples for row in group}) == 1, 'Rain column count changed')
        print(scene)
        if differences:
            print('RGB MAE', differences)
        for key in samples[0][0]:
            print(key, *(describe([row[key] for row in group]) for group in samples))


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('control', type=Path)
    parser.add_argument('candidate', type=Path)
    args = parser.parse_args()
    compare(args.control, args.candidate)
