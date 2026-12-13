package net.vulkanmod.glredirect;

import cpw.mods.modlauncher.api.ITransformer;
import cpw.mods.modlauncher.api.ITransformerVotingContext;
import cpw.mods.modlauncher.api.TransformerVoteResult;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.objectweb.asm.tree.ClassNode;

import java.util.Set;
import java.util.stream.Collectors;

/** Applies the shared rewrite contract to the scanned candidate classes, behind the cold-switch backend gates. */
final class GlRedirectTransformer implements ITransformer<ClassNode> {
    private static final Logger LOGGER = LogManager.getLogger("VulkanModGLRedirect");
    private final GlCandidateScanner scanner;

    private final GlCallRewriter rewriter;
    private final Set<Target> targets;

    GlRedirectTransformer(GlRedirectRules rules, Set<String> candidates, GlCandidateScanner scanner) {
        this.scanner = scanner;
        this.rewriter = new GlCallRewriter(rules);
        this.targets = candidates.stream().map(Target::targetClass).collect(Collectors.toUnmodifiableSet());
    }

    @Override
    public ClassNode transform(ClassNode input, ITransformerVotingContext context) {
        String className = input.name;
        String reason = scanner.exclusionFor(className.replace('/', '.'));
        if (reason != null) {
            LOGGER.info("VULKANMOD_GL_REDIRECT class={} reason={} source=service", className, reason);
            GlRedirectStats.skipped(reason);
            return input;
        }
        GlCallRewriter.Result result = rewriter.rewrite(input);
        switch (result.outcome()) {
            case NO_GL -> LOGGER.debug("VULKANMOD_GL_REDIRECT class={} reason=no-gl source=service", className);
            case REWRITTEN -> {
                LOGGER.info("VULKANMOD_GL_REDIRECT class={} reason=processed direct={} ldc={} indy={} capabilities={} source=service",
                        className, result.direct(), result.ldc(), result.indy(), result.capabilities());
                GlRedirectStats.processed(result.direct() + result.ldc() + result.indy(), result.capabilities());
            }
            case INCOMPLETE -> {
                GlRedirectStats.incomplete(result.unmapped());
                LOGGER.info("VULKANMOD_GL_REDIRECT class={} reason=incomplete unmapped={} unsupported_constant={} source=service",
                        className, result.unmapped(), result.unsupported());
                // The compatibility backlog: implementing these signatures lets this class convert automatically.
                LOGGER.info("VULKANMOD_GL_REDIRECT_MISSING class={} signatures={}", className, result.missing());
            }
        }
        return input;
    }

    @Override
    public TransformerVoteResult castVote(ITransformerVotingContext context) {
        return TransformerVoteResult.YES;
    }

    @Override
    public Set<Target> targets() {
        return targets;
    }

    @Override
    public String[] labels() {
        return new String[]{"vulkanmod_gl_redirect"};
    }
}
