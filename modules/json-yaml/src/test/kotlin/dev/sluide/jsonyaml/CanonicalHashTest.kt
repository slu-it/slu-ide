package dev.sluide.jsonyaml

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Test

/** The fingerprint behind the Sort Keys re-check: what it tells apart and what it ignores. */
class CanonicalHashTest {
    private fun fingerprint(build: CanonicalHash.() -> Unit): Long = CanonicalHash().apply(build).result()

    private fun CanonicalHash.leaf(
        value: String,
        label: String = "l",
    ) = leaf(label, value, 0, value.length)

    private fun CanonicalHash.sequence(
        label: String = "s",
        body: CanonicalHash.() -> Unit,
    ) {
        open(false, label)
        body()
        close()
    }

    private fun CanonicalHash.mapping(
        label: String = "m",
        body: CanonicalHash.() -> Unit,
    ) {
        open(true, label)
        body()
        close()
    }

    @Test
    fun `a leaf differs by its value and its label`() {
        assertNotEquals(fingerprint { leaf("x") }, fingerprint { leaf("y") })
        assertNotEquals(fingerprint { leaf("x", "a") }, fingerprint { leaf("x", "b") })
        assertNotEquals(fingerprint { leaf("ab") }, fingerprint { leaf("ba") })
        assertNotEquals(fingerprint { leaf("a") }, fingerprint { leaf("a\u0000") })
        assertNotEquals(fingerprint { leaf("") }, fingerprint { leaf("\u0000") })
    }

    @Test
    fun `a leaf reads only the given range of its text`() {
        assertEquals(fingerprint { leaf("l", "abcd", 1, 3) }, fingerprint { leaf("bc") })
        assertNotEquals(fingerprint { leaf("l", "abcd", 1, 3) }, fingerprint { leaf("l", "abcd", 0, 2) })
    }

    @Test
    fun `sequences tell order and count apart`() {
        val xy =
            fingerprint {
                sequence {
                    leaf("x")
                    leaf("y")
                }
            }
        val yx =
            fingerprint {
                sequence {
                    leaf("y")
                    leaf("x")
                }
            }
        assertNotEquals(xy, yx)
        assertNotEquals(
            fingerprint { sequence { leaf("x") } },
            fingerprint {
                sequence {
                    leaf("x")
                    leaf("x")
                }
            },
        )
        assertNotEquals(fingerprint { sequence { } }, fingerprint { sequence { leaf("x") } })
        assertEquals(
            xy,
            fingerprint {
                sequence {
                    leaf("x")
                    leaf("y")
                }
            },
        )
    }

    @Test
    fun `a mapping ignores the order of its entries and nothing else`() {
        val forward =
            fingerprint {
                mapping {
                    leaf("k")
                    leaf("v")
                    leaf("k2")
                    leaf("w")
                }
            }
        val backward =
            fingerprint {
                mapping {
                    leaf("k2")
                    leaf("w")
                    leaf("k")
                    leaf("v")
                }
            }
        assertEquals(forward, backward)
        assertNotEquals(
            forward,
            fingerprint {
                mapping {
                    leaf("k")
                    leaf("w")
                    leaf("k2")
                    leaf("v")
                }
            },
        )
        assertNotEquals(
            forward,
            fingerprint {
                mapping {
                    leaf("k")
                    leaf("v")
                }
            },
        )
        assertNotEquals(
            fingerprint {
                mapping {
                    leaf("k")
                    leaf("v")
                }
            },
            fingerprint {
                mapping {
                    leaf("k")
                    leaf("v")
                    leaf("k")
                    leaf("v")
                }
            },
        )
        assertNotEquals(
            fingerprint {
                mapping {
                    leaf("k")
                    leaf("v")
                }
            },
            fingerprint {
                mapping {
                    leaf("v")
                    leaf("k")
                }
            },
        )
    }

    @Test
    fun `a mapping and a sequence with the same label and items differ`() {
        assertNotEquals(
            fingerprint {
                open(true, "L")
                leaf("k")
                leaf("v")
                close()
            },
            fingerprint {
                open(false, "L")
                leaf("k")
                leaf("v")
                close()
            },
        )
        assertNotEquals(fingerprint { mapping("a") { } }, fingerprint { mapping("b") { } })
        assertNotEquals(fingerprint { sequence("a") { } }, fingerprint { sequence("b") { } })
    }

    @Test
    fun `nesting counts`() {
        assertNotEquals(fingerprint { sequence { sequence { leaf("x") } } }, fingerprint { sequence { leaf("x") } })
        assertNotEquals(
            fingerprint {
                sequence {
                    sequence { leaf("x") }
                    sequence { leaf("y") }
                }
            },
            fingerprint {
                sequence {
                    sequence {
                        leaf("x")
                        leaf("y")
                    }
                }
            },
        )
        assertNotEquals(
            fingerprint {
                sequence {
                    sequence { leaf("x") }
                    leaf("y")
                }
            },
            fingerprint {
                sequence {
                    sequence {
                        leaf("x")
                        leaf("y")
                    }
                }
            },
        )
        assertNotEquals(
            fingerprint {
                mapping {
                    leaf("k")
                    sequence { leaf("v") }
                }
            },
            fingerprint {
                mapping {
                    leaf("k")
                    leaf("v")
                }
            },
        )
        assertNotEquals(
            fingerprint {
                mapping {
                    sequence { leaf("k") }
                    leaf("v")
                }
            },
            fingerprint {
                mapping {
                    leaf("k")
                    sequence { leaf("v") }
                }
            },
        )
    }

    @Test
    fun `top-level items are in order, and none differs from one`() {
        assertNotEquals(
            fingerprint {
                leaf("x")
                leaf("y")
            },
            fingerprint {
                leaf("y")
                leaf("x")
            },
        )
        assertNotEquals(fingerprint { }, fingerprint { leaf("x") })
        assertNotEquals(
            fingerprint { leaf("x") },
            fingerprint {
                leaf("x")
                leaf("x")
            },
        )
    }

    @Test
    fun `duplicate keys keep their order, as the last one wins`() {
        val firstOne =
            fingerprint {
                mapping {
                    leaf("k")
                    leaf("1")
                    leaf("k")
                    leaf("2")
                }
            }
        val firstTwo =
            fingerprint {
                mapping {
                    leaf("k")
                    leaf("2")
                    leaf("k")
                    leaf("1")
                }
            }
        assertNotEquals(firstOne, firstTwo)
        assertEquals(
            fingerprint {
                mapping {
                    leaf("k")
                    leaf("1")
                    leaf("j")
                    leaf("0")
                    leaf("k")
                    leaf("2")
                }
            },
            fingerprint {
                mapping {
                    leaf("j")
                    leaf("0")
                    leaf("k")
                    leaf("1")
                    leaf("k")
                    leaf("2")
                }
            },
        )
        assertNotEquals(
            fingerprint {
                mapping {
                    leaf("k")
                    leaf("1")
                    leaf("j")
                    leaf("0")
                    leaf("k")
                    leaf("2")
                }
            },
            fingerprint {
                mapping {
                    leaf("k")
                    leaf("2")
                    leaf("j")
                    leaf("0")
                    leaf("k")
                    leaf("1")
                }
            },
        )
    }

    @Test
    fun `a million different leaves give a million different fingerprints`() {
        val seen = HashSet<Long>()
        for (i in 0 until 1_000_000) seen += fingerprint { leaf("k$i") }
        assertEquals(1_000_000, seen.size)
    }

    @Test
    fun `three duplicate keys keep their order`() {
        assertNotEquals(
            fingerprint {
                mapping {
                    leaf("k")
                    leaf("1")
                    leaf("k")
                    leaf("2")
                    leaf("k")
                    leaf("3")
                }
            },
            fingerprint {
                mapping {
                    leaf("k")
                    leaf("1")
                    leaf("k")
                    leaf("3")
                    leaf("k")
                    leaf("2")
                }
            },
        )
    }
}
