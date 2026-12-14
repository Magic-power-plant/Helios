package org.spongepowered.asm.mixin; public @interface Mixin { Class<?>[] value(); int priority() default 1000; }
