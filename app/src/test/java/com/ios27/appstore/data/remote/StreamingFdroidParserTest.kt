package com.ios27.appstore.data.remote

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class StreamingFdroidParserTest {

    @Test
    fun parsesArrayStyleAppsAndPairsPackages() = runBlocking {
        val json = """
            {
              "repo": { "name": "IzzyOnDroid", "timestamp": 1730000000000 },
              "apps": [
                {
                  "packageName": "org.example.one",
                  "name": "App One",
                  "summary": "First app",
                  "categories": ["Tools", "Internet"]
                },
                {
                  "packageName": "org.example.nopkg",
                  "name": "No APK App"
                }
              ],
              "packages": {
                "org.example.one": [
                  { "versionName": "1.0", "versionCode": 10, "apkName": "one_10.apk", "size": 12345 },
                  { "versionName": "1.1", "versionCode": 11, "apkName": "one_11.apk", "size": 23456 }
                ],
                "org.example.orphan": [
                  { "versionName": "2.0", "versionCode": 20, "apkName": "orphan.apk" }
                ]
              }
            }
        """.trimIndent()

        val collected = mutableListOf<StreamingFdroidParser.ParsedApp>()
        StreamingFdroidParser.parse(ByteArrayInputStream(json.toByteArray()), NetworkModule.gson) { batch ->
            collected += batch
        }

        assertEquals(2, collected.size)
        val one = collected.first { it.packageName == "org.example.one" }
        assertEquals("App One", one.app.name)
        assertEquals(2, one.versions.size)
        assertEquals(1730000000000L, one.repoTimestamp)

        val noPkg = collected.first { it.packageName == "org.example.nopkg" }
        assertTrue(noPkg.versions.isEmpty())
    }

    @Test
    fun parsesObjectMapAppsAndPackagesBeforeApps() = runBlocking {
        val json = """
            {
              "packages": {
                "org.example.two": [
                  { "versionName": "2.0", "versionCode": 200, "apkName": "two_200.apk" }
                ]
              },
              "apps": {
                "org.example.two": {
                  "name": "App Two",
                  "summary": "Map-style index entry"
                }
              },
              "repo": { "timestamp": 1700000000000 }
            }
        """.trimIndent()

        val collected = mutableListOf<StreamingFdroidParser.ParsedApp>()
        StreamingFdroidParser.parse(ByteArrayInputStream(json.toByteArray()), NetworkModule.gson) { batch ->
            collected += batch
        }

        assertEquals(1, collected.size)
        assertEquals("org.example.two", collected[0].packageName)
        assertEquals("App Two", collected[0].app.name)
        assertEquals(1, collected[0].versions.size)
        assertEquals(200L, collected[0].versions[0].versionCode)
    }

    @Test
    fun emitsFixedSizeBatchesAndHandlesNullPackages() = runBlocking {
        val total = StreamingFdroidParser.BATCH_SIZE * 2 + 5
        val appsJson = (1..total).joinToString(",") { i ->
            """{"packageName":"org.pkg.app$i","name":"App $i"}"""
        }
        val pkgsJson = (1..total).joinToString(",") { i ->
            """"org.pkg.app$i":[{"versionCode":$i,"apkName":"app$i.apk"}]"""
        }
        val json = """{"repo":{"timestamp":10},"apps":[$appsJson],"packages":{$pkgsJson,"org.null":null}}"""

        val batchSizes = mutableListOf<Int>()
        val totalParsed = mutableListOf<StreamingFdroidParser.ParsedApp>()
        StreamingFdroidParser.parse(ByteArrayInputStream(json.toByteArray()), NetworkModule.gson) { batch ->
            batchSizes += batch.size
            totalParsed += batch
        }

        assertEquals(listOf(100, 100, 5), batchSizes)
        assertEquals(total, totalParsed.size)
    }

    @Test
    fun handlesEmptyOrNonObjectStreamGracefully() = runBlocking {
        val collected = mutableListOf<StreamingFdroidParser.ParsedApp>()
        StreamingFdroidParser.parse(ByteArrayInputStream("[]".toByteArray()), NetworkModule.gson) {
            collected += it
        }
        assertTrue(collected.isEmpty())
    }
}
