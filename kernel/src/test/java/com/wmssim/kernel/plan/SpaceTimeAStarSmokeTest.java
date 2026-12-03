package com.wmssim.kernel.plan;

import com.wmssim.kernel.layout.Layout;
import com.wmssim.kernel.layout.LayoutCompiler;
import com.wmssim.kernel.layout.Layouts;
import com.wmssim.kernel.model.Pos;
import com.wmssim.kernel.traffic.ReservationTable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNotNull;

class SpaceTimeAStarSmokeTest {

    @Test
    void dockToInnerRingHasPath() {
        Layout layout = LayoutCompiler.compile(Layouts.l2(), 10);
        ReservationTable reservations = new ReservationTable(layout);
        SpaceTimeAStar planner = new SpaceTimeAStar(layout, reservations);
        var path = planner.plan(0, new Pos(5, 0), new Pos(11, 4), 0, 1000, 200_000);
        assertNotNull(path, "dock -> inner ring should have a path");
    }
}
