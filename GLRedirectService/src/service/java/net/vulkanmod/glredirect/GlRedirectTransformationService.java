package net.vulkanmod.glredirect;

import cpw.mods.modlauncher.api.IEnvironment;
import cpw.mods.modlauncher.api.ITransformationService;
import cpw.mods.modlauncher.api.ITransformer;
import net.minecraftforge.fml.loading.LoadingModList;
import net.minecraftforge.fml.loading.FMLLoader;
import net.minecraftforge.api.distmarker.Dist;
import net.vulkanmod.glredirect.bootstrap.integration.opengl.GlRedirectLaunchState;
import net.vulkanmod.glredirect.bootstrap.backend.BackendSelection;
import net.minecraftforge.fml.loading.moddiscovery.ModFileInfo;
import net.minecraftforge.forgespi.language.IModInfo;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Automatic GL call-site redirection for every installed mod. Unlike a Forge JS coremod, whose targets must be
 * named up front, this service scans all mod files once FML has discovered them (transformers() runs after scan
 * completion) and targets each class that references GL. Whether a class is actually rewritten is decided by the
 * shared contract in {@link GlCallRewriter}: all of its GL sites must be covered.
 */
public final class GlRedirectTransformationService implements ITransformationService {
    public static final String DISABLED_FLAG = "vulkanmod.glRedirect.disabled";
    private static final Logger LOGGER = LogManager.getLogger("VulkanModGLRedirect");
    private static final Set<String> SKIPPED_MODS = Set.of("minecraft", "forge");
    private static final String OWN_MOD = "vulkanmod";

    @Override
    public String name() {
        return "vulkanmod_gl_redirect";
    }

    @Override
    public void initialize(IEnvironment environment) {
    }

    @Override
    public void onLoad(IEnvironment env, Set<String> otherServices) {
    }

    @Override
    @SuppressWarnings("rawtypes")
    public List<ITransformer> transformers() {
        if (Boolean.getBoolean(DISABLED_FLAG)) {
            LOGGER.info("VULKANMOD_GL_REDIRECT_SCAN disabled");
            return List.of();
        }
        long start = System.nanoTime();
        GlRedirectRules rules;
        try {
            rules = GlRedirectRules.loadBundled();
        } catch (Exception e) {
            LOGGER.error("VULKANMOD_GL_REDIRECT_SCAN configuration rejected", e);
            return List.of();
        }
        LoadingModList modList = LoadingModList.get();
        if (modList == null) {
            LOGGER.error("VULKANMOD_GL_REDIRECT_SCAN no mod list available; nothing will be redirected");
            return List.of();
        }
        boolean client = FMLLoader.getDist() == Dist.CLIENT;
        if (client) BackendSelection.prepareBeforeScan();
        var launch = GlRedirectLaunchState.freeze(client, modList);
        LOGGER.info("VULKANMOD_GL_REDIRECT stage=before-scan decision={}", launch);
        if (!launch.vulkanBackend()) return List.of();
        GlCandidateScanner scanner = new GlCandidateScanner(rules, launch.plan().excludedPrefixes, launch.plan().protectedTargets);
        Set<String> candidates = new LinkedHashSet<>();
        Map<String, String> mixinExcluded = new LinkedHashMap<>();
        Map<String, Integer> excludedById = new LinkedHashMap<>();
        int files = 0;
        int classes = 0;
        for (ModFileInfo info : modList.getModFiles()) {
            Set<String> ids = new LinkedHashSet<>();
            for (IModInfo mod : info.getMods()) ids.add(mod.getModId());
            if (ids.stream().anyMatch(SKIPPED_MODS::contains)) continue;
            var blacklisted = rules.exclusions().stream()
                    .filter(rule -> rule.mods().stream().anyMatch(ids::contains)).toList();
            for (var exclusion : blacklisted) {
                LOGGER.info("VULKANMOD_GL_REDIRECT_SCAN blacklisted mods={} exclusion={}", ids, exclusion.id());
                excludedById.merge(exclusion.id(), 1, Integer::sum);
            }
            try {
                GlCandidateScanner.Result result = scanner.scan(info.getFile().getSecureJar().getRootPath());
                files++;
                classes += result.classes();
                // Own classes are never targets, but own mixins still protect their GL injection points.
                if (!ids.contains(OWN_MOD) && blacklisted.isEmpty()) candidates.addAll(result.candidates());
                result.mixinExcluded().forEach((target, reason) -> mixinExcluded.merge(target, reason, GlCandidateScanner::combine));
                result.excluded().values().forEach(id -> excludedById.merge(id, 1, Integer::sum));
                if (!result.candidates().isEmpty() && !ids.contains(OWN_MOD) && blacklisted.isEmpty()) {
                    LOGGER.debug("VULKANMOD_GL_REDIRECT_SCAN mods={} candidates={}", ids, result.candidates().size());
                }
            } catch (Exception e) {
                // One unreadable file must not cost every other mod its redirection.
                LOGGER.error("VULKANMOD_GL_REDIRECT_SCAN failed for mods={}", ids, e);
            }
        }
        for (Map.Entry<String, String> entry : mixinExcluded.entrySet()) {
            if (candidates.remove(entry.getKey())) {
                LOGGER.info("VULKANMOD_GL_REDIRECT_SCAN mixin-excluded class={} mixin={}", entry.getKey(), entry.getValue());
            }
        }
        LOGGER.info("VULKANMOD_GL_REDIRECT_SCAN files={} classes={} candidates={} mixin_excluded={} excluded={} mappings={} ms={}",
                files, classes, candidates.size(), mixinExcluded.size(), excludedById, rules.mappingCount(),
                (System.nanoTime() - start) / 1_000_000);
        GlRedirectStats.scanned(candidates.size());
        if (candidates.isEmpty()) return List.of();
        return List.of(new GlRedirectTransformer(rules, candidates, scanner));
    }
}
