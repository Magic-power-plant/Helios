package com.mojang.blaze3d.vertex;

public record VertexFormatElement(Usage getUsage) {
    public enum Usage { POSITION, PADDING }
}
