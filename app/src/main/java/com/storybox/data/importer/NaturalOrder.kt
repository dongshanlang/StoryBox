package com.storybox.data.importer

/**
 * 自然序比较：连续数字按数值比较（"第2集" < "第10集"），其余字符按不区分大小写的字典序。
 */
object NaturalOrder : Comparator<String> {
    override fun compare(a: String, b: String): Int {
        var i = 0
        var j = 0
        while (i < a.length && j < b.length) {
            val ca = a[i]
            val cb = b[j]
            if (ca.isDigit() && cb.isDigit()) {
                var si = i
                while (si < a.length && a[si].isDigit()) si++
                var sj = j
                while (sj < b.length && b[sj].isDigit()) sj++
                val cmp = compareNumeric(a.substring(i, si), b.substring(j, sj))
                if (cmp != 0) return cmp
                i = si
                j = sj
            } else {
                val cmp = compareChar(ca, cb)
                if (cmp != 0) return cmp
                i++
                j++
            }
        }
        val remaining = (a.length - i) - (b.length - j)
        return if (remaining != 0) remaining else a.compareTo(b)
    }

    private fun compareNumeric(x: String, y: String): Int {
        val trimmedX = x.trimStart('0')
        val trimmedY = y.trimStart('0')
        if (trimmedX.length != trimmedY.length) return trimmedX.length - trimmedY.length
        val cmp = trimmedX.compareTo(trimmedY)
        if (cmp != 0) return cmp
        return x.length - y.length
    }

    private fun compareChar(a: Char, b: Char): Int {
        val lowerA = a.lowercaseChar()
        val lowerB = b.lowercaseChar()
        return if (lowerA != lowerB) lowerA.compareTo(lowerB) else a.compareTo(b)
    }
}
