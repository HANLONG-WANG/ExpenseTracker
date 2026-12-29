package com.yohaku.expensetracker.data.command

import kotlinx.serialization.json.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CommandCapabilitiesTest {
    @Test fun streamedConfirmationMatchesOriginalCanonicalBytes(){
        val mixed=buildJsonArray{
            add(buildJsonObject{
                put("店\nA",JsonNull)
                put("quoted\"",buildJsonArray{add(9);add("返金");add(false)})
            })
            add(CommandRegistry().export())
        }
        assertEquals(sha256(canonical(mixed).toString()),digest(mixed))
    }

    @Test fun everyCapabilityExamplePassesItsActualInputValidator() {
        val registry=CommandRegistry()
        // Examples are input fragments. Supply only the typed prior outputs they explicitly
        // reference; real object existence and domain prerequisites belong to device preview.
        val schema=registry.planSchema()
        val definitions=schema.getValue("\$defs").jsonObject
        val branches=schema.getValue("properties").jsonObject.getValue("steps").jsonObject.getValue("items").jsonObject.getValue("oneOf").jsonArray
        assertEquals(95,registry.capabilities.size)
        assertEquals(registry.capabilities.map{it.name}.toSet()+"stepReference",definitions.keys)
        assertEquals(registry.capabilities.map{it.name}.toSet(),branches.map{it.jsonObject.getValue("properties").jsonObject.getValue("command").jsonObject.getValue("const").jsonPrimitive.content}.toSet())
        assertEquals(95,branches.size)
        val outputTypes=registry.capabilities.flatMap{it.outputs.entries}.groupBy({it.key},{it.value})
        for(adapter in registry.adapters) {
            val capability=adapter.capability
            val prior=mutableMapOf<String,MutableMap<String,String>>()
            fun references(value:JsonElement) {
                when(value) {
                    is JsonObject -> if(value.keys==setOf("ref","output")) {
                        val output=value.getValue("output").jsonPrimitive.content
                        val type=outputTypes.getValue(output).distinct().single()
                        prior.getOrPut(value.getValue("ref").jsonPrimitive.content){mutableMapOf()}[output]=type
                    } else value.values.forEach(::references)
                    is JsonArray -> value.forEach(::references)
                    else -> Unit
                }
            }
            try {
                references(capability.example)
                assertEquals(capability.inputSchema,definitions.getValue(capability.name))
                val plan=CommandPlan("yohaku.command-plan",1,"11111111-1111-4111-8111-111111111111","book",registry.catalogDigest,"0".repeat(64),
                    steps=listOf(CommandStep("example",capability.name,capability.version,capability.example)))
                validateSchema(encoded(plan),schema,"plan",prior,definitions)
                adapter.validate(capability.example)
            } catch(error:Exception) {
                throw AssertionError("能力示例不能通过本机输入校验：${capability.name}",error)
            }
        }
    }

    @Test fun categoryAndTemplateKindsMatchLedgerSupport() {
        for(adapter in listOf(CategoryAdapter("save"),TemplateAdapter("save"))) {
            val kind=adapter.capability.inputSchema.getValue("properties").jsonObject.getValue("kind").jsonObject
            assertEquals(listOf("EXPENSE","INCOME"),kind.getValue("enum").jsonArray.map{it.jsonPrimitive.content})
        }
    }

    @Test fun merchantSaveModesUseTypedTargetsAndRejectMixedIntents() {
        val adapter=ContactAdapter("merchant")
        fun validate(input:String,prior:Map<String,Map<String,String>> = emptyMap()) {
            val value=commandJson.parseToJsonElement(input).jsonObject
            validateSchema(value,adapter.capability.inputSchema,"input",prior)
            adapter.validate(value)
        }
        listOf("""{"name":"New"}""", """{"merchant":"id","name":"Renamed","note":""}""",
            """{"originalName":"Raw","name":"New"}""", """{"originalName":"Raw","name":"Raw","merchant":null,"targetMerchant":null}""",
            """{"originalName":"Raw","targetMerchant":"id"}""").forEach{validate(it)}
        val reference="""{"originalName":"Raw","targetMerchant":{"ref":"prior","output":"merchant"}}"""
        validate(reference,mapOf("prior" to mapOf("merchant" to "merchant")))
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java){validate(reference,mapOf("prior" to mapOf("merchant" to "account")))}
        listOf("{}", """{"originalName":"Raw"}""", """{"name":"New","targetMerchant":"id"}""",
            """{"merchant":"id","originalName":"Raw","name":"New"}""", """{"merchant":"id","originalName":"Raw","targetMerchant":"other"}""",
            """{"originalName":" ","name":"New"}""").forEach{input->
            org.junit.Assert.assertThrows(input,IllegalArgumentException::class.java){validate(input)}
        }
    }

    @Test fun examplesMatchRegistryExport() {
        val root=File(System.getProperty("yohaku.repositoryRoot")?:"../..").canonicalFile
        val registry=CommandRegistry()
        val artifacts=mapOf("examples/capabilities.valid.json" to canonical(registry.export()),"command-plan.v1.schema.json" to canonical(registry.planSchema()))+travelArtifacts()
        val regenerate="在 android/ 运行 ./gradlew -Dyohaku.updateCapabilities=true :app:testDebugUnitTest --tests com.yohaku.expensetracker.data.command.CommandCapabilitiesTest"
        val workbench=File(root,"docs/mcp-implementation-handoff-package/reference/lib/formats")
        val protocol="yohaku-command-protocol-v1.md"
        val source=File(root,"android/app/src/main/assets/$protocol").readBytes()
        for(copy in listOf(File(root,"docs/formats/$protocol"),File(root,"docs/android-cloud-handoff-package/formats/$protocol"),File(workbench,protocol))){
            if(java.lang.Boolean.getBoolean("yohaku.updateCapabilities"))copy.writeBytes(source)
            assertTrue(copy.path,source.contentEquals(copy.readBytes()))
        }
        for((name,actual) in artifacts) {
            val files=mutableListOf(File(root,"docs/formats/$name"),File(root,"docs/android-cloud-handoff-package/formats/$name"))
            if(name.startsWith("travel-")||name.startsWith("trip-"))files+=File(workbench,name)
            if(name=="examples/travel-profile.valid.json")files+=File(workbench,"travel-profile.json")
            if(java.lang.Boolean.getBoolean("yohaku.updateCapabilities")) {
                val rendered=Json { prettyPrint=true }.encodeToString(JsonElement.serializer(),actual)+"\n"
                files.forEach{it.parentFile.mkdirs();it.writeText(rendered)}
            }
            for(file in files) {
                assertTrue("缺少生成文件 ${file.path}。$regenerate",file.isFile)
                val saved=canonical(Json.parseToJsonElement(file.readText()))
                assertEquals("生成文件与真实注册表不一致：${file.path}。$regenerate",actual,saved)
            }
        }
    }
}
