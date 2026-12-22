import groovy.json.JsonOutput
import groovy.json.JsonSlurper

android {
    namespace = "app.morphe.extension.instagram"

    defaultConfig {
        minSdk = 26
    }
}

val mappings = rootProject.file("docs/mappings")
val catalog = mappings.resolve("recommended_flags.json")
// Keep the shared v3 file frozen for existing clients. Versioned catalogs start at 456.
val versionMappings = fileTree(mappings) { include("*.json") }.filter {
    it.nameWithoutExtension.matches(Regex("""\d+(\.\d+){4}""")) && it.name.substringBefore('.').toInt() >= 456
}

val generateRecommendedFlags = tasks.register("generateRecommendedFlags") {
    description = "Generate Instagram recommended flags for each supported mapping"
    inputs.file(catalog).withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.files(versionMappings).withPathSensitivity(PathSensitivity.RELATIVE)
    outputs.files(versionMappings.elements.map { files ->
        files.map { mappings.resolve("recommended_flags/${it.asFile.name}") }
    })

    doLast {
        val json = JsonSlurper()
        val source = json.parse(catalog, "UTF-8") as Map<*, *>
        val flags = (source["flags"] as List<*>).map { it as Map<*, *> }
        // Use "exclude": {"<version>": ["<id>"]} when an ID still exists but no longer works.
        val exclusionsByVersion = source["exclude"] as Map<*, *>
        val versions = versionMappings.map { it.nameWithoutExtension }.toSet()
        require(versions.containsAll(exclusionsByVersion.keys)) {
            "Unknown Instagram versions: ${exclusionsByVersion.keys - versions}"
        }

        val flagNames = mutableMapOf<String, String>()
        val flagId = Regex("""\d+(::\d+)?""")
        for (flag in flags) {
            val names = flag["_comment"] as Map<*, *>
            val codes = (flag["code"] as String).split(',')
            require(codes.toSet() == names.keys) { "Missing or stale ID names for ${flag["name"]}" }
            for (id in codes) {
                require(flagId.matches(id) && id !in flagNames) { "Invalid or duplicate flag ID: $id" }
                flagNames[id] = names[id] as String
            }
        }

        fun mappedNames(mapping: File): Map<String, String> {
            val mapped = mutableMapOf<String, String>()
            for (row in json.parse(mapping, "UTF-8") as List<*>) {
                // Mapping rows are groupId:name followed by fieldId:name pairs.
                val fields = (row as String).split(':')
                require(fields.size % 2 == 0) { "Invalid mapping in ${mapping.name}: $row" }
                mapped[fields[0]] = fields[1]
                for (i in 2 until fields.size step 2) {
                    mapped["${fields[0]}::${fields[i]}"] = "${fields[1]}::${fields[i + 1]}"
                }
            }
            return mapped
        }

        for (mapping in versionMappings) {
            val version = mapping.nameWithoutExtension
            val unavailable = (exclusionsByVersion[version] as List<*>?).orEmpty().toSet()
            require(flagNames.keys.containsAll(unavailable)) {
                "Unknown exclusions for $version: ${unavailable - flagNames.keys}"
            }

            val mapped = mappedNames(mapping)
            // An ID reused for a different MetaConfig must not inherit a saved choice.
            val active = flagNames.filter { (id, name) ->
                id !in unavailable && mapped[id] == name
            }.keys.toMutableSet()

            // A group override normally covers every field, including those with separate preferences.
            val excluded = flagNames.keys - active
            val restrictedGroups = excluded.map { it.substringBefore("::") }.intersect(active)
            val groupFields = mutableMapOf<String, List<String>>()
            for (group in restrictedGroups) {
                val fields = mapped.keys.filter { it.startsWith("$group::") && it !in excluded }
                if (fields.isEmpty()) active.remove(group) else groupFields[group] = fields
            }

            val entries = flags.mapNotNull { flag ->
                val key = flag["code"] as String
                val code = key.split(',').filter { it in active }.joinToString(",")
                if (code.isEmpty()) return@mapNotNull null

                val entry = linkedMapOf(
                    "category" to flag["category"],
                    "name" to flag["name"],
                    "desc" to flag["desc"],
                    "code" to code,
                )
                // Preferences, translations and backups identify a group by its full, ordered key.
                if (code != key) entry["key"] = key
                flag["type"]?.let { entry["type"] = it }
                JsonOutput.toJson(entry)
            }
            require(entries.isNotEmpty()) { "No recommended flags for Instagram $version" }
            val restrictions = if (groupFields.isEmpty()) "" else
                "  \"groupFields\": ${JsonOutput.toJson(groupFields)},\n"
            val content = entries.joinToString(
                separator = ",\n    ",
                prefix = "{\n  \"version\": \"$version\",\n${restrictions}  \"flags\": [\n    ",
                postfix = "\n  ]\n}\n",
            )
            val output = mappings.resolve("recommended_flags/${mapping.name}")
            if (!output.exists() || output.readText().replace("\r\n", "\n") != content) {
                output.writeText(content)
            }
        }
    }
}

dependencies {
    compileOnly(project(":extensions:shared:library"))
    compileOnly(project(":extensions:instagram:stub"))
    compileOnly(libs.morphe.extensions.library)
    compileOnly(libs.annotation)
    compileOnly(libs.appcompat)

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.17")
    testImplementation(libs.appcompat)
    testImplementation(project(":extensions:shared:library"))
    testImplementation(libs.morphe.extensions.library)
    testRuntimeOnly(project(":extensions:instagram:stub"))
}

tasks.withType<Test>().configureEach {
    inputs.files(generateRecommendedFlags).withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.file(rootProject.file("patches/src/main/kotlin/app/crimera/patches/instagram/utils/Constants.kt"))
        .withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.files(rootProject.fileTree("docs/mappings") { include("*.json") })
        .withPathSensitivity(PathSensitivity.RELATIVE)
}
