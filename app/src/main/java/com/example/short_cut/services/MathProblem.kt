// 하드 모드 수학 문제
// 하드 모드 3단계 팝업에 쓰는 문제, 정답, 오답 보기를 만든다.
package com.example.short_cut.services

// 하드 모드 수학 문제. 숫자 3개(1~99) + 연산자 2개
// 연산자 둘 중 하나는 곱셈이고 나머지는 덧셈/뺄셈. 곱셈이 앞에 올지 뒤에 올지는 랜덤
// 예: "11 + 29 × 6 = ?" (곱셈 먼저 해서 11 + 174 = 185)
// 나눗셈은 정수로 안 떨어져서 뺐다
internal fun generateMathProblem(): Pair<String, Long> {
    val a = (1..99).random()
    val b = (1..99).random()
    val c = (1..99).random()

    val addSub = listOf("+", "-").random()   // 나머지 한 자리는 덧셈/뺄셈 중 하나
    val mulFirst = (0..1).random() == 0       // 곱셈을 앞/뒤 어디에 둘지 랜덤
    val op1 = if (mulFirst) "×" else addSub
    val op2 = if (mulFirst) addSub else "×"

    fun apply(x: Long, op: String, y: Long): Long = when (op) {
        "+" -> x + y
        "-" -> x - y
        "×" -> x * y
        else -> error("unknown op: $op")
    }

    // 곱셈은 항상 하나라서 곱셈 쪽을 먼저 계산
    val result: Long = if (mulFirst) {
        apply(a.toLong() * b, op2, c.toLong())   // (a*b) op2 c
    } else {
        apply(a.toLong(), op1, b.toLong() * c)   // a op1 (b*c)
    }

    return "$a $op1 $b $op2 $c = ?" to result
}

// 정답의 1의 자리는 그대로 두고, 나머지 자릿수는 모두 다른 숫자로 바꾼 오답을 count 개 생성
// (1자리 정답이면 앞에 1~2 자리를 새로 붙여 만듦)
internal fun generateWrongAnswers(correct: Long, count: Int): List<Long> {
    val absValue = if (correct < 0) -correct else correct
    val sign = if (correct < 0) -1L else 1L
    val digits = absValue.toString().toCharArray()
    val onesIdx = digits.size - 1
    val candidates = linkedSetOf<Long>()

    var attempt = 0
    while (candidates.size < count && attempt < 500) {
        attempt++
        val candidate: Long = if (digits.size == 1) {
            // 1자리 정답: 앞에 자릿수 1~2개 prefix
            val prefixLen = (1..2).random()
            val sb = StringBuilder()
            for (k in 0 until prefixLen) {
                sb.append(if (k == 0) ('1'..'9').random() else ('0'..'9').random())
            }
            sb.append(digits[0])
            sb.toString().toLong() * sign
        } else {
            val newDigits = digits.copyOf()
            for (i in 0 until onesIdx) {
                val orig = newDigits[i]
                var pick: Char
                val pool = if (i == 0) ('1'..'9') else ('0'..'9')  // 맨 앞은 0 불가
                do { pick = pool.random() } while (pick == orig)
                newDigits[i] = pick
            }
            String(newDigits).toLong() * sign
        }
        if (candidate != correct) candidates.add(candidate)
    }
    return candidates.toList()
}
