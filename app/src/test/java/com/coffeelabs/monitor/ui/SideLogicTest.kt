package com.coffeelabs.monitor.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SideLogicTest {

    @Test fun soNaTelaGrande() {
        assertTrue("Fold aberto em pé", SideLogic.fits(706, 706))
        assertTrue("Fold aberto deitado", SideLogic.fits(706, 822))
        assertFalse("Fold fechado", SideLogic.fits(369, 369))
        assertFalse("celular comum deitado", SideLogic.fits(412, 915))
        assertFalse("janela dividida estreita", SideLogic.fits(706, 420))
        assertTrue(SideLogic.width(true) < SideLogic.width(false))
    }

    @Test fun barrinha() {
        assertTrue(SideLogic.drop(rail = false, dx = -60f))
        assertFalse(SideLogic.drop(rail = true, dx = 60f))
        assertTrue(SideLogic.drop(rail = true, dx = 10f))
        assertFalse(SideLogic.drop(rail = false, dx = -10f))
        assertFalse(SideLogic.drop(rail = false, dx = 80f))
    }

    @Test fun cascataMostraAListaInteira() {
        // com a lista toda aberta, nenhuma linha pode ficar apagada (a partir da 12ª ela sumia aos poucos)
        for (i in 0..60) assertEquals("linha $i", 1f, ChatsLogic.stagger(1f, i), 0.001f)
    }
}
