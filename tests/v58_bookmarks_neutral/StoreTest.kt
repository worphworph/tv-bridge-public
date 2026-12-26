package com.phlox.tvwebbrowser
import android.content.Context
import org.junit.Test
import org.junit.Assert.*
import java.nio.file.Files
class StoreTest {
    @Test fun nativePersistenceAndIsolation() {
        val dir = Files.createTempDirectory("local-bookmark").toFile()
        try {
            val ctx=Context(dir)
            val url="generated:document"
            assertNull(BridgeLocalBookmarks.aliasFor(ctx,url))
            BridgeGeneratedPreview.issued.add(url)
            val alias=BridgeLocalBookmarks.aliasFor(ctx,url)!!
            assertNull(BridgeLocalBookmarks.read(ctx,alias))
            assertTrue(BridgeLocalBookmarks.save(ctx,alias,url,emptySet()))
            assertTrue(BridgeLocalBookmarks.save(ctx,alias,url,setOf(alias)))
            BridgeGeneratedPreview.issued.clear()
            assertEquals(url,BridgeLocalBookmarks.read(ctx,alias))
            assertEquals(alias,BridgeLocalBookmarks.aliasFor(ctx,url))
            assertNull(BridgeLocalBookmarks.read(ctx,BridgeLocalBookmarks.PREFIX+"../outside"))
            AppContext.kidsProfile=true
            assertNull(BridgeLocalBookmarks.read(ctx,alias))
            AppContext.kidsProfile=false
            java.io.File(dir,"bridge-local-bookmarks/"+alias.substringAfter(":")).writeText("generated:tampered")
            assertNull(BridgeLocalBookmarks.read(ctx,alias))
        } finally { AppContext.kidsProfile=false; dir.deleteRecursively() }
    }
    @Test fun capacityAndReclaim() {
        val dir=Files.createTempDirectory("local-bookmark").toFile()
        try {
            val ctx=Context(dir); val retained=mutableSetOf<String>()
            repeat(32){ val url="generated:fixture"+it; BridgeGeneratedPreview.issued.add(url); val alias=BridgeLocalBookmarks.aliasFor(ctx,url)!!
                assertTrue(BridgeLocalBookmarks.save(ctx,alias,url,retained)); retained.add(alias) }
            val extra="generated:extra"; BridgeGeneratedPreview.issued.add(extra); val alias=BridgeLocalBookmarks.aliasFor(ctx,extra)!!
            assertFalse(BridgeLocalBookmarks.save(ctx,alias,extra,retained))
            retained.remove(retained.first())
            assertTrue(BridgeLocalBookmarks.save(ctx,alias,extra,retained))
        } finally { dir.deleteRecursively() }
    }
}
