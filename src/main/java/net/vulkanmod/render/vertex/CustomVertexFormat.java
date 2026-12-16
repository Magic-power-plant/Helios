package net.vulkanmod.render.vertex;

import com.google.common.collect.ImmutableMap;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;

public class CustomVertexFormat {
    private static float POSITION_OFFSET = 4.0f;

    public static final VertexFormatElement ELEMENT_POSITION =
            new VertexFormatElement(0, VertexFormatElement.Type.SHORT, VertexFormatElement.Usage.POSITION, 4);
    public static final VertexFormatElement ELEMENT_UV0 =
            new VertexFormatElement(0, VertexFormatElement.Type.USHORT, VertexFormatElement.Usage.UV, 2);
    public static final VertexFormatElement ELEMENT_COLOR =
            new VertexFormatElement(0, VertexFormatElement.Type.UINT, VertexFormatElement.Usage.COLOR, 1);
    public static final VertexFormatElement ELEMENT_MATERIAL_ID =
            new VertexFormatElement(0, VertexFormatElement.Type.INT, VertexFormatElement.Usage.GENERIC, 1);
    public static final VertexFormatElement ELEMENT_NORMAL =
            new VertexFormatElement(0, VertexFormatElement.Type.BYTE, VertexFormatElement.Usage.NORMAL, 4);
    public static final VertexFormatElement ELEMENT_MID_TEXCOORD =
            new VertexFormatElement(1, VertexFormatElement.Type.USHORT, VertexFormatElement.Usage.UV, 2);
    public static final VertexFormatElement ELEMENT_TANGENT =
            new VertexFormatElement(2, VertexFormatElement.Type.BYTE, VertexFormatElement.Usage.UV, 4);
    public static final VertexFormatElement ELEMENT_MID_BLOCK =
            new VertexFormatElement(3, VertexFormatElement.Type.BYTE, VertexFormatElement.Usage.UV, 4);

    private static final ImmutableMap<String, VertexFormatElement> TERRAIN_PREFIX =
            ImmutableMap.<String, VertexFormatElement>builder()
                    .put("Position", ELEMENT_POSITION)
                    .put("UV0", ELEMENT_UV0)
                    .put("Color", ELEMENT_COLOR)
                    .build();
    public static final VertexFormat COMPACT_TERRAIN = new VertexFormat(TERRAIN_PREFIX);
    public static final VertexFormat COMPRESSED_TERRAIN =
            new VertexFormat(ImmutableMap.<String, VertexFormatElement>builder()
                    .putAll(TERRAIN_PREFIX)
                    .put("MaterialId", ELEMENT_MATERIAL_ID)
                    .put("Normal", ELEMENT_NORMAL)
                    .build());

    public static final VertexFormat NONE = new VertexFormat(ImmutableMap.of());

    public static void setPositionOffset(float positionOffset) {
        POSITION_OFFSET = positionOffset;
    }

    public static float getPositionOffset() {
        return POSITION_OFFSET;
    }
}
