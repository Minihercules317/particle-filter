// Filter Core's API rule (design/filter-core.md, step 4.5): a filter mod's own code uses Filter Core only through
// filtercore.api, so the rest of the core can change without breaking it. Applied by both build scripts to every build
// but the core's own, with extra["moduleSources"] set to the mod's src/main/java. `check` (and so `build`) runs it.
// Tests and the dev-only test mods (src/test, src/gametest) may reach further.

val moduleSources = extra["moduleSources"] as File

val checkCoreApi = tasks.register("checkCoreApi") {
    group = "verification"
    description = "Fails if the mod's own code uses Filter Core outside filtercore.api."
    inputs.dir(moduleSources)
    doLast {
        // A class of the core named outside the API: imported, or written out in full (not inside a string or comment).
        val outside = Regex("""\bfiltercore\.(?!api\.)[a-z]\w*(\.\w+)*\.[A-Z]|\bfiltercore\.[A-Z]""")
        val problems = moduleSources.walkTopDown().filter { it.isFile && it.extension == "java" }.flatMap { file ->
            file.readLines().withIndex().mapNotNull { (i, line) ->
                val code = line.replace(Regex(""""([^"\\]|\\.)*""""), "\"\"").substringBefore("//")
                if (code.trimStart().startsWith("*") || !outside.containsMatchIn(code)) null
                else "${file.relativeTo(moduleSources)}:${i + 1}: ${line.trim()}"
            }
        }.toList()
        if (problems.isNotEmpty()) {
            throw GradleException("Use Filter Core only through filtercore.api (add what's missing there):\n" + problems.joinToString("\n"))
        }
    }
}
tasks.named("check") { dependsOn(checkCoreApi) }
