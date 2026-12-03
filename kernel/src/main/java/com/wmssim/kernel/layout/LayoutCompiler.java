package com.wmssim.kernel.layout;

import java.util.List;

/** 校验 + 编译。任何违规都抛 {@link LayoutException}，不返回半成品布局。 */
public final class LayoutCompiler {

    private LayoutCompiler() {
    }

    public static Layout compile(LayoutSpec spec, int fleet) {
        List<Violation> violations = LayoutValidator.validate(spec, fleet);
        if (!violations.isEmpty()) {
            throw new LayoutException(spec.name(), violations);
        }
        return new Layout(spec, LayoutHash.of(spec));
    }

    /** 只校验，不构造 Layout；CLI 的 --validate-only 用这个。 */
    public static List<Violation> validate(LayoutSpec spec, int fleet) {
        return LayoutValidator.validate(spec, fleet);
    }
}
