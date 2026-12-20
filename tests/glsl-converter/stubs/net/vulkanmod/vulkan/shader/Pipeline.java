package net.vulkanmod.vulkan.shader;
public final class Pipeline {public static final class Builder {public static int getStageFromString(String s){return switch(s){case "vertex"->1;case "fragment"->2;case "vertex_fragment","all"->3;case "compute"->0x20;default->throw new IllegalArgumentException(s);};}}}
