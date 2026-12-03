package com.wmssim.kernel.sim;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.wmssim.kernel.model.Pos;
import org.junit.jupiter.api.Test;

class TaskStateMachineTest {

    @Test
    void taskMustBeReleasedBeforeAssignment() {
        Task task = new Task(1, new Pos(0, 0), new Pos(1, 0), 0);
        assertFalse(task.released());
        assertThrows(IllegalStateException.class, () -> task.assignTo(0, 0));

        task.release(7);
        assertTrue(task.released());
        assertEquals(7, task.createdTick());
        task.assignTo(0, 7);
        assertEquals(TaskStatus.TO_PICK, task.status());
        assertEquals(0, task.agvId());
    }

    @Test
    void followsWhitelistAndRecordsTimestamps() {
        Task task = new Task(2, new Pos(0, 0), new Pos(1, 0), 0);
        task.release(3);
        task.assignTo(1, 3);
        task.transitionTo(TaskStatus.PICKING, 5);
        task.transitionTo(TaskStatus.TO_DROP, 7);
        task.transitionTo(TaskStatus.DROPPING, 9);
        task.transitionTo(TaskStatus.RETURNING, 11);
        task.transitionTo(TaskStatus.DONE, 11);

        assertEquals(5, task.pickStartTick());
        assertEquals(2, task.waitTicks());
        assertEquals(11, task.dropTick());
        assertEquals(11, task.doneTick());
        assertTrue(task.status().terminal());
    }

    @Test
    void illegalTransitionThrows() {
        Task task = new Task(3, new Pos(0, 0), new Pos(1, 0), 0);
        task.release(0);
        assertThrows(IllegalStateException.class,
                () -> task.transitionTo(TaskStatus.DONE, 1));
    }
}
