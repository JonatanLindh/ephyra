package dev.jdtech.jellyfin.architecture

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Every line of `compose_stability.conf` that names our own code still names something (#1157). The
 * Compose compiler says nothing about a pattern that matches no class, so the line for the item
 * models (`dev.jdtech.jellyfin.models.Findroid*`) matched nothing from #774 on, and the models were
 * unstable again without anyone noticing.
 *
 * A line counts as alive when a top-level class, interface or object declared in a production
 * Kotlin file matches it: `*` stands for one part of a name, `**` for any number of parts, as the
 * compiler reads them. Lines for other code (`java.time.*`, `kotlin.collections.*`) are not
 * checked: their classes are not in the tree.
 *
 * The classes a line matches must also be immutable: no `var` and no property of a mutable type in
 * the files that declare them.
 */
class ComposeStabilityConfigTest {

    @Test
    fun `every pattern of the stability config for our code matches a class`() {
        val config = ProjectTree.root.resolve(CONFIG)
        assertTrue(config.isFile, "$CONFIG not found")
        val patterns = ownPatterns(config.readText())
        assertTrue(patterns.isNotEmpty(), "$CONFIG names none of our classes")
        val dead = patterns.filter { pattern -> declaredClasses.none { pattern.matches(it) } }
        assertTrue(
            dead.isEmpty(),
            dead.joinToString("\n") {
                "$CONFIG: `${it.text}` matches no class. Name the classes where they are now, " +
                    "or remove the line."
            },
        )
    }

    @Test
    fun `the check finds the pattern that went dead in #774`() {
        val patterns = ownPatterns("// models\n$OWN_PREFIX" + "models.Findroid*\n")
        assertEquals(1, patterns.size)
        assertTrue(declaredClasses.none { patterns.single().matches(it) })
        assertTrue(declaredClasses.any { it == "${OWN_PREFIX}domain.catalog.model.Movie" })
    }

    /**
     * A class the config marks stable has to be immutable: the compiler takes the config's word for
     * it, and a change to a `var` field or a mutable collection would not recompose. A pattern that
     * names a whole package (`domain.catalog.model.*`) would also cover a class added there later,
     * so every file that declares a matched class may declare no `var` and no property of a mutable
     * type.
     */
    @Test
    fun `the classes the stability config matches are immutable`() {
        val patterns = ownPatterns(ProjectTree.root.resolve(CONFIG).readText())
        val matched = classesByFile.filterValues { classes ->
            classes.any { name -> patterns.any { it.matches(name) } }
        }
        assertTrue(
            matched.keys.any { it.endsWith("/domain/catalog/model/Movie.kt") },
            "The check sees none of the item models, so it looks at the wrong files",
        )
        val files = ProjectTree.productionKotlinFiles
        val mutable =
            matched.keys.associateWith { mutableDeclarations(files.getValue(it).readText()) }
        val violations = mutable.filterValues { it.isNotEmpty() }
        assertTrue(
            violations.isEmpty(),
            violations.entries.joinToString("\n") { (path, found) ->
                "$path declares ${found.joinToString()}, but $CONFIG marks its classes stable. " +
                    "Make the class immutable, or narrow the pattern in $CONFIG so it no longer " +
                    "matches the class."
            },
        )
    }

    @Test
    fun `the immutability check finds a var and a mutable type`() {
        val found =
            mutableDeclarations(
                """
                data class Bad(
                    var name: String,
                    val ids: MutableList<String>,
                    val counts: IntArray,
                ) {
                    // var hidden: String in a comment does not count
                    val cache = hashMapOf<String, Int>()
                    private val state: MutableStateFlow<Int> = MutableStateFlow(0)
                }
                """,
            )
        assertEquals(
            listOf(
                "var name",
                "val ids: MutableList",
                "val counts: IntArray",
                "val cache = hashMapOf",
                "val state: MutableStateFlow",
            ),
            found,
        )
    }

    private class Pattern(val text: String) {
        private val regex =
            Regex(
                text.split("**").joinToString(".*") { part ->
                    part.split('*').joinToString("[^.]*") { Regex.escape(it) }
                },
            )

        fun matches(className: String): Boolean = regex.matches(className)
    }

    private companion object {
        const val CONFIG = "compose_stability.conf"
        const val OWN_PREFIX = "dev.jdtech.jellyfin."

        val PACKAGE = Regex("""^package\s+([\w.]+)""", RegexOption.MULTILINE)
        val TOP_LEVEL_CLASS =
            Regex(
                """^(?:(?:public|internal|private|data|sealed|enum|value|annotation|abstract|open|fun)\s+)*(?:class|interface|object)\s+(\w+)""",
                RegexOption.MULTILINE,
            )

        val COMMENT = Regex("""/\*.*?\*/|//[^\n]*""", RegexOption.DOT_MATCHES_ALL)
        val PROPERTY = Regex("""\b(var|val)\s+(\w+)\s*(?::\s*([^=\n]*))?(?:=\s*(\w+))?""")
        val MUTABLE_TYPE =
            Regex(
                """\b(Mutable\w*|ArrayList|HashMap|HashSet|LinkedHashMap|LinkedHashSet|Array|(?:Int|Long|Short|Byte|Char|Float|Double|Boolean|UInt|ULong|UShort|UByte)Array)\b""",
            )
        val MUTABLE_FACTORY =
            Regex(
                """mutable\w*|MutableStateFlow|arrayListOf|hashMapOf|hashSetOf|linkedMapOf|linkedSetOf|arrayOf|\w+ArrayOf|ArrayList|HashMap|HashSet""",
            )

        /**
         * The full name of every top-level class, interface and object in production code, by the
         * path of the file that declares it.
         */
        val classesByFile: Map<String, List<String>> by lazy {
            ProjectTree.productionKotlinFiles.mapValues { (_, file) ->
                val text = file.readText()
                val pkg = PACKAGE.find(text)?.groupValues?.get(1) ?: return@mapValues emptyList()
                TOP_LEVEL_CLASS.findAll(text).map { "$pkg.${it.groupValues[1]}" }.toList()
            }
        }

        val declaredClasses: Set<String> by lazy { classesByFile.values.flatten().toSet() }

        /**
         * The `var` properties of [source] and its properties of a mutable type, by their type or
         * by what creates them (`val ids = mutableListOf()`). Comments are left out.
         */
        fun mutableDeclarations(source: String): List<String> =
            PROPERTY.findAll(source.replace(COMMENT, ""))
                .mapNotNull { match ->
                    val (keyword, name, type, initializer) = match.destructured
                    when {
                        keyword == "var" -> "var $name"
                        else ->
                            MUTABLE_TYPE.find(type)?.let { "val $name: ${it.value}" }
                                ?: initializer
                                    .takeIf { MUTABLE_FACTORY.matches(it) }
                                    ?.let { "val $name = $it" }
                    }
                }
                .toList()

        fun ownPatterns(config: String): List<Pattern> =
            config
                .lineSequence()
                .map { it.substringBefore("//").trim() }
                .filter { it.startsWith(OWN_PREFIX) }
                .map(::Pattern)
                .toList()
    }
}
