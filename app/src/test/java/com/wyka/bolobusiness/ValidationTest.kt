package com.wyka.bolobusiness
import org.junit.Test
import org.junit.Assert.*
class ValidationTest {
 @Test fun currencies(){assertEquals(5000L,fils("5")!!);assertEquals(125L,fils("0.125")!!);assertNull(fils("-5"));assertNull(fils("0.0001"));assertNull(fils("NaN"))}
 @Test fun names(){assertEquals(normalizedName("أحمد"),normalizedName("احمد"));assertEquals("ahmed",normalizedName(" Ahmed "))}
}
