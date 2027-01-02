package com.example.keyboard

/**
 * Compact, zero-dependency Prefix Tree (Trie) optimized for real-time offline
 * Bangla phonetic typing:
 * - O(L) longest-match rule lookup for the phonetic transliterator
 * - O(L + K) frequency-ranked prefix completion lookup for dictionary suggestions
 */
class PhoneticRuleTrie<T> {
    private class Node<T> {
        val children = HashMap<Char, Node<T>>(4)
        var value: T? = null
    }

    private val root = Node<T>()

    fun insert(pattern: String, value: T) {
        var cur = root
        for (ch in pattern) {
            cur = cur.children.getOrPut(ch) { Node() }
        }
        cur.value = value
    }

    /**
     * Finds the longest matching pattern starting at [startIndex] in [input].
     * Returns pair of (matchedValue, consumedLength) or null if no rule matches.
     */
    fun findLongest(input: String, startIndex: Int, maxLen: Int = 6): Pair<T, Int>? {
        var cur = root
        var bestVal: T? = null
        var bestLen = 0
        val end = (startIndex + maxLen).coerceAtMost(input.length)
        var idx = startIndex
        while (idx < end) {
            val next = cur.children[input[idx]] ?: break
            cur = next
            idx++
            val v = cur.value
            if (v != null) {
                bestVal = v
                bestLen = idx - startIndex
            }
        }
        return if (bestVal != null && bestLen > 0) bestVal to bestLen else null
    }
}

/**
 * Dictionary prefix Trie storing ranked Roman keys so typing prefixes like "bh", "shom",
 * or "pori" returns top-frequency Bangla suggestions in microseconds without scanning
 * the entire vocabulary.
 */
class RankedPrefixTrie(private val maxPerNode: Int = 10) {
    private class Node {
        val children = HashMap<Char, Node>(4)
        val topKeys = ArrayList<Entry>(4)
    }

    private data class Entry(val key: String, val rank: Int)

    private val root = Node()

    fun insert(key: String, rank: Int) {
        if (key.isEmpty()) return
        var cur = root
        for (ch in key) {
            val next = cur.children.getOrPut(ch) { Node() }
            addTopEntry(next.topKeys, key, rank)
            cur = next
        }
    }

    fun getTopKeys(prefix: String, excludeExact: String = prefix, limit: Int = 10): List<String> {
        if (prefix.isEmpty()) return emptyList()
        var cur = root
        for (ch in prefix) {
            cur = cur.children[ch] ?: return emptyList()
        }
        val out = ArrayList<String>(limit)
        for (e in cur.topKeys) {
            if (e.key != excludeExact && e.key.length <= prefix.length + 6) {
                out.add(e.key)
                if (out.size >= limit) break
            }
        }
        return out
    }

    private fun addTopEntry(list: ArrayList<Entry>, key: String, rank: Int) {
        val existingIdx = list.indexOfFirst { it.key == key }
        if (existingIdx >= 0) {
            if (rank < list[existingIdx].rank) {
                list[existingIdx] = Entry(key, rank)
                list.sortBy { it.rank }
            }
            return
        }
        if (list.size < maxPerNode) {
            list.add(Entry(key, rank))
            list.sortBy { it.rank }
        } else if (rank < list.last().rank) {
            list[list.lastIndex] = Entry(key, rank)
            list.sortBy { it.rank }
        }
    }
}
