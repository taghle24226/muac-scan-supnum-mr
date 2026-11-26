package mr.supnum.muacscan.core.io

import java.util.Locale

/** Tiny JSON writer (no dependency in `core`): maps, lists, strings, numbers, booleans, null. */
object Json {
    fun write(value: Any?): String = StringBuilder().also { append(it, value, 0) }.toString()

    private fun append(sb: StringBuilder, v: Any?, indent: Int) {
        when (v) {
            null -> sb.append("null")
            is Boolean -> sb.append(v)
            is Int, is Long -> sb.append(v)
            is Double -> sb.append(if (v.isFinite()) String.format(Locale.ROOT, "%.9g", v).let(::trim) else "null")
            is Float -> append(sb, v.toDouble(), indent)
            is String -> string(sb, v)
            is Enum<*> -> string(sb, v.name)
            is Map<*, *> -> {
                sb.append("{")
                v.entries.forEachIndexed { i, (k, value) ->
                    if (i > 0) sb.append(",")
                    sb.append("\n").append(" ".repeat(indent + 1))
                    string(sb, k.toString()); sb.append(": ")
                    append(sb, value, indent + 1)
                }
                if (v.isNotEmpty()) sb.append("\n").append(" ".repeat(indent))
                sb.append("}")
            }
            is Iterable<*> -> {
                sb.append("[")
                v.forEachIndexed { i, x -> if (i > 0) sb.append(", "); append(sb, x, indent + 1) }
                sb.append("]")
            }
            is DoubleArray -> append(sb, v.toList(), indent)
            is IntArray -> append(sb, v.toList(), indent)
            else -> error("unsupported JSON value ${v::class}")
        }
    }

    /** Removes trailing zeros of %g output and keeps exponent notation valid. */
    private fun trim(s: String): String {
        val (mant, exp) = s.split('e', 'E').let { it[0] to it.getOrNull(1) }
        val m = if (mant.contains('.')) mant.trimEnd('0').trimEnd('.') else mant
        return if (exp != null) "${m}e${exp.toInt()}" else m
    }

    private fun string(sb: StringBuilder, s: String) {
        sb.append('"')
        for (c in s) when {
            c == '"' -> sb.append("\\\"")
            c == '\\' -> sb.append("\\\\")
            c == '\n' -> sb.append("\\n")
            c == '\r' -> sb.append("\\r")
            c == '\t' -> sb.append("\\t")
            c < ' ' -> sb.append(String.format(Locale.ROOT, "\\u%04x", c.code))
            else -> sb.append(c)
        }
        sb.append('"')
    }
}
