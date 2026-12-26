package com.coffeelabs.monitor.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/** 2.5.0: a aula do Hélio no chat Earth anda com os gestos. */
class EarthLessonTest {
    @Test fun cadaGestoPassaParaOProximo() {
        assertEquals(1, EarthLesson.next(0, Gesture.TURN, setOf(Gesture.TURN)))
        assertEquals(-1, EarthLesson.next(0, Gesture.ZOOM, setOf(Gesture.ZOOM)))
        // o que você já fez não é pedido de novo
        assertEquals(2, EarthLesson.next(0, Gesture.TURN, setOf(Gesture.TURN, Gesture.ZOOM)))
        assertEquals(3, EarthLesson.next(1, Gesture.ZOOM, Gesture.entries.toSet()))
        assertEquals(-1, EarthLesson.next(3, Gesture.TAP, setOf(Gesture.TAP)))
        assertEquals(4, EarthLesson.TEXT.size)
    }
}
