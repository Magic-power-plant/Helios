package net.vulkanmod.render.shaderpack;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;
import java.util.Map;

/** Maps vanilla shader/vertex-format categories to the fixed Iris gbuffer program ids. */
public final class IrisProgramMapper {
    private static final Map<String, String> EXACT = Map.ofEntries(
            Map.entry("position", "Basic"),
            Map.entry("position_color", "Basic"),
            Map.entry("position_color_lightmap", "TexturedLit"),
            Map.entry("position_tex", "Textured"),
            Map.entry("position_tex_color", "Textured"),
            Map.entry("position_tex_color_normal", "TexturedLit"),
            Map.entry("position_tex_lightmap_color_normal", "TexturedLit"),
            Map.entry("rendertype_lines", "Line"),
            Map.entry("rendertype_line", "Line"),
            Map.entry("rendertype_terrain_solid", "Terrain"),
            Map.entry("rendertype_terrain_cutout_block", "Terrain"),
            Map.entry("rendertype_terrain_cutout_mipmapped_block", "Terrain"),
            Map.entry("rendertype_entity_solid", "Entities"),
            Map.entry("rendertype_entity_cutout", "Entities"),
            Map.entry("rendertype_entity_cutout_no_cull", "Entities"),
            Map.entry("rendertype_entity_cutout_no_cull_z_offset", "Entities"),
            Map.entry("rendertype_entity_smooth_cutout", "Entities"),
            Map.entry("rendertype_entity_no_outline", "Entities"),
            Map.entry("rendertype_entity_alpha", "EntitiesTrans"),
            Map.entry("rendertype_entity_translucent", "EntitiesTrans"),
            Map.entry("rendertype_entity_translucent_cull", "EntitiesTrans"),
            Map.entry("rendertype_entity_glint", "Entities"),
            Map.entry("rendertype_entity_glint_direct", "Entities"),
            Map.entry("rendertype_armor_cutout_no_cull", "Entities"),
            Map.entry("rendertype_water_mask", "Water"),
            Map.entry("rendertype_weather", "Weather"),
            Map.entry("rendertype_lightning", "Weather"),
            Map.entry("rendertype_tripwire", "Textured")
    );

    private IrisProgramMapper() {
    }

    /** Returns an {@code IrisProgramId} constant name, or {@code null} when vanilla should handle the draw. */
    public static @Nullable String programName(@Nullable String shaderName, @Nullable VertexFormat format) {
        String name = normalize(shaderName);
        if (!name.isEmpty()) {
            String exact = EXACT.get(name);
            if (exact != null) return exact;
            if (name.contains("terrain") || name.contains("block")) return "Terrain";
            if (name.contains("entity_translucent") || name.contains("entity_alpha")) return "EntitiesTrans";
            if (name.contains("entity") || name.contains("armor") || name.contains("leash")) return "Entities";
            if (name.contains("particle") || name.contains("sparkle")) return "Particles";
            if (name.contains("weather") || name.contains("lightning")) return "Weather";
            if (name.contains("cloud")) return "Clouds";
            if (name.contains("sky") || name.contains("sun") || name.contains("moon") || name.contains("star")) return "SkyBasic";
            if (name.contains("water")) return "Water";
            if (name.contains("hand") || name.contains("held_item")) return "Hand";
            if (name.contains("line")) return "Line";
            if (name.contains("textured_lit") || name.contains("lightmap")) return "TexturedLit";
            if (name.contains("textured") || name.contains("texture") || name.contains("tex")) return "Textured";
            if (name.equals("position") || name.contains("color")) return "Basic";
        }
        return fromFormat(format);
    }

    private static @Nullable String fromFormat(@Nullable VertexFormat format) {
        if (format == null) return null;
        if (format == DefaultVertexFormat.BLOCK) return "Terrain";
        if (format == DefaultVertexFormat.NEW_ENTITY) return "Entities";
        if (format == DefaultVertexFormat.POSITION_COLOR_NORMAL
                || format == DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL
                || format == DefaultVertexFormat.POSITION_TEX_LIGHTMAP_COLOR) return "TexturedLit";
        if (format == DefaultVertexFormat.POSITION_TEX || format == DefaultVertexFormat.POSITION_TEX_COLOR
                || format == DefaultVertexFormat.POSITION_COLOR_TEX_LIGHTMAP) return "Textured";
        if (format == DefaultVertexFormat.POSITION || format == DefaultVertexFormat.POSITION_COLOR
                || format == DefaultVertexFormat.POSITION_COLOR_LIGHTMAP) return "Basic";
        return null;
    }

    private static String normalize(@Nullable String shaderName) {
        if (shaderName == null) return "";
        String name = shaderName;
        int colon = name.indexOf(':');
        if (colon >= 0) name = name.substring(colon + 1);
        if (name.startsWith("shaders/")) name = name.substring("shaders/".length());
        if (name.endsWith(".vsh") || name.endsWith(".fsh")) name = name.substring(0, name.length() - 4);
        return name.toLowerCase(Locale.ROOT);
    }
}
