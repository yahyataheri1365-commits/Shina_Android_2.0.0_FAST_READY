package com.example.ai

/**
 * Input normalization shared by the Android client and its unit tests.
 * The Shina Next OTP API accepts Iranian mobile numbers and exactly six digits.
 */
internal object IranianOtpRules {
    fun normalizePhone(raw: String): String {
        val digits = normalizeDigits(raw).filter { it in '0'..'9' }
        val local = when {
            digits.startsWith("0098") && digits.length == 14 -> "0" + digits.drop(4)
            digits.startsWith("98") && digits.length == 12 -> "0" + digits.drop(2)
            digits.startsWith("9") && digits.length == 10 -> "0" + digits
            else -> digits
        }
        require(local.matches(Regex("^09\\d{9}$"))) {
            "شماره موبایل معتبر نیست؛ شماره ایران را مانند 09123456789 وارد کنید."
        }
        return local
    }

    fun normalizeOtpCode(raw: String): String {
        val code = normalizeDigits(raw).filter { it in '0'..'9' }
        require(code.length == 6) { "کد پیامکی باید دقیقاً ۶ رقم باشد." }
        return code
    }

    private fun normalizeDigits(raw: String): String = buildString(raw.length) {
        raw.forEach { ch ->
            append(
                when (ch) {
                    in '۰'..'۹' -> ('0'.code + (ch - '۰')).toChar()
                    in '٠'..'٩' -> ('0'.code + (ch - '٠')).toChar()
                    else -> ch
                }
            )
        }
    }
}
