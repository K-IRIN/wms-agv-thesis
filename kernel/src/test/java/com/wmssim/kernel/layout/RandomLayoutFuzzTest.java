package com.wmssim.kernel.layout;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

import com.wmssim.kernel.model.Cell;
import com.wmssim.kernel.model.CellKind;
import com.wmssim.kernel.model.Edge;
import com.wmssim.kernel.model.Pos;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

/** 校验器不能因为任意随机图而抛异常；违规要返回列表，不能崩。 */
class RandomLayoutFuzzTest {

    @Test
    void validatorNeverThrowsOnRandomSpecs() {
        Random random = new Random(42);
        assertDoesNotThrow(() -> {
            for (int iteration = 0; iteration < 500; iteration++) {
                int width = 3 + random.nextInt(10);
                int height = 3 + random.nextInt(10);
                List<Cell> cells = new ArrayList<>();
                for (int y = 0; y < height; y++) {
                    for (int x = 0; x < width; x++) {
                        if (random.nextInt(4) == 0) {
                            continue;
                        }
                        CellKind kind = CellKind.values()[random.nextInt(CellKind.values().length)];
                        cells.add(new Cell(new Pos(x, y), kind,
                                random.nextBoolean(), random.nextBoolean(), random.nextBoolean()));
                    }
                }
                List<Edge> edges = new ArrayList<>();
                for (int i = 0; i < cells.size() * 2; i++) {
                    Cell from = cells.get(random.nextInt(cells.size()));
                    Cell to = cells.get(random.nextInt(cells.size()));
                    edges.add(new Edge(from.pos(), to.pos()));
                }
                LayoutValidator.validate(new LayoutSpec("fuzz-" + iteration, width, height, cells, edges),
                        1 + random.nextInt(8));
            }
        });
    }
}
