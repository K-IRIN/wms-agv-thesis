package com.wmssim.kernel.layout;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.wmssim.kernel.model.CellKind;
import com.wmssim.kernel.model.Pos;
import java.util.List;
import org.junit.jupiter.api.Test;

/** P3 充电支路的布局约束：左右分散、每桩有队列格、不再挤在停车道。 */
class ChargingLayoutTest {

    @Test
    void chargersAreSplitOnBothSidesAndHaveQueueCells() {
        for (String name : List.of("L1", "L2", "L3", "M2")) {
            LayoutSpec spec = Layouts.byName(name);
            Layout layout = LayoutCompiler.compile(spec, Layouts.fleetOf(name));
            List<Pos> chargers = layout.chargerCells();
            assertFalse(chargers.isEmpty(), name + " 没有充电桩");
            assertTrue(chargers.stream().anyMatch(pos -> pos.x() == 0), name + " 左侧没有充电桩");
            assertTrue(chargers.stream().anyMatch(pos -> pos.x() == layout.width() - 1),
                    name + " 右侧没有充电桩");
            for (Pos charger : chargers) {
                assertTrue(charger.y() < layout.height() - 1, name + " 充电桩不应在停车道上");
                assertTrue(layout.out(charger).size() == 1,
                        name + " 充电桩应只有一个出口: " + charger);
                Pos exit = layout.out(charger).get(0);
                assertTrue(layout.cell(exit).kind() == CellKind.RING,
                        name + " 充电桩应直接回到环线: " + charger);
                assertTrue(layout.in(charger).size() == 1,
                        name + " 充电桩应只有一个入口: " + charger);
                Pos queue = layout.in(charger).get(0);
                assertTrue(layout.cell(queue).kind() == CellKind.FLOOR,
                        name + " 充电桩前应有队列格: " + charger);
                assertTrue(layout.cell(queue).bypass() || layout.cell(queue).waiting(),
                        name + " 队列格应显式标 bypass/waiting: " + queue);
            }
        }
    }
}
