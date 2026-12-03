package com.hydra.assistant
import org.junit.Assert.*
import org.junit.Test
class ShizukuTouchPolicyTest {
    @Test fun supportedKeys(){assertEquals("7",ShizukuTouchPolicy.key("7"));assertEquals("+",ShizukuTouchPolicy.key("plus"));assertNull(ShizukuTouchPolicy.key("send"));assertNull(ShizukuTouchPolicy.key("7; input tap 20 30"))}
    @Test fun focus(){assertEquals("com.google.android.calculator",ShizukuTouchPolicy.focus("  mCurrentFocus=Window{aa u0 com.google.android.calculator/.Calculator}"));assertNull(ShizukuTouchPolicy.focus("mCurrentFocus=Window{aa u0 com.android.settings/.Settings}"))}
    @Test fun bounds(){assertEquals(20 to 30,ShizukuTouchPolicy.center("[10,20][30,40]"));assertNull(ShizukuTouchPolicy.center("[30,20][10,40]"))}
    @Test fun labels(){assertEquals("7",ShizukuTouchPolicy.nodeKey("","seven","com.google.android.calculator:id/digit_7"));assertEquals("=",ShizukuTouchPolicy.nodeKey("","equals",""));assertNull(ShizukuTouchPolicy.nodeKey("Pay","Payment","unknown"))}
}
