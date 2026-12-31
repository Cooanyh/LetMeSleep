package com.letmesleep.app.feature.update

import org.junit.Assert.*
import org.junit.Test

class UpdatesTest {
    private val valid = """{"versionCode":3,"versionName":"0.3.1","url":"https://static.coren.xin/letmesleep/releases/LetMeSleep-0.3.1-beta.apk","sha256":"${"a".repeat(64)}","size":1200,"notes":"更新"}"""
    @Test fun acceptsValidRelease() { assertEquals(3, Updates.parse(valid).versionCode) }
    @Test fun rejectsForeignHost() { assertThrows(Exception::class.java) { Updates.parse(valid.replace("static.coren.xin", "example.org")) } }
    @Test fun rejectsTraversalAndQuery() {
        assertThrows(Exception::class.java) { Updates.parse(valid.replace("LetMeSleep-0.3.1-beta.apk", "%2e%2e/test.apk")) }
        assertThrows(Exception::class.java) { Updates.parse(valid.replace(".apk\"", ".apk?x=1\"")) }
    }
    @Test fun rejectsWrongHashAndSize() {
        assertThrows(Exception::class.java) { Updates.parse(valid.replace("a".repeat(64), "x".repeat(64))) }
        assertThrows(Exception::class.java) { Updates.parse(valid.replace("1200", "100000001")) }
    }
}
