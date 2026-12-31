package com.science.gtnl.mixins.early.gregtech;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import gregtech.api.structure.error.TranslatableText;

@Mixin(targets = "gregtech.api.structure.error.LangText", remap = false)
public interface AccessorLangText {

    @Accessor("key")
    String gtnl$key();

    @Accessor("args")
    TranslatableText[] gtnl$args();
}
