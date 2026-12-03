package com.wmssim.kernel.layout;

import java.util.List;
import java.util.stream.Collectors;

/** 布局不合法。异常消息里带全部违规项，便于直接贴到论文或日志里。 */
public final class LayoutException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final transient List<Violation> violations;

    public LayoutException(String layoutName, List<Violation> violations) {
        super("布局 " + layoutName + " 未通过校验:\n"
                + violations.stream().map(Violation::toString).collect(Collectors.joining("\n")));
        this.violations = List.copyOf(violations);
    }

    public List<Violation> violations() {
        return violations;
    }
}
