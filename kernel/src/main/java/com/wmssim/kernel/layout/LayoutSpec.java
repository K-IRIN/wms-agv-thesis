package com.wmssim.kernel.layout;

import com.wmssim.kernel.model.Cell;
import com.wmssim.kernel.model.Edge;
import java.util.List;

/**
 * 布局的不可变描述。它只是数据，不保证已通过 A1–A6；校验由 {@link LayoutValidator} 负责。
 */
public record LayoutSpec(
        String name,
        int width,
        int height,
        List<Cell> cells,
        List<Edge> edges) {

    public LayoutSpec {
        cells = List.copyOf(cells);
        edges = List.copyOf(edges);
    }
}
