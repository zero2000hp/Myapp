package com.example.ui.components

import androidx.annotation.DrawableRes
import com.example.R
import com.example.model.CookingStep

data class CookingStepVisual(
    @param:DrawableRes val drawableRes: Int,
    val badgeLabel: String,
    val contentDescription: String
)

/**
 * Resolves a clear, senior-friendly cooking-action illustration for any cooking step.
 * Uses explicit AI actionType when available, and falls back to Vietnamese verb matching
 * so already-saved recipes in Firestore also display matching step illustrations immediately.
 */
fun resolveCookingStepVisual(step: CookingStep): CookingStepVisual {
    val action = step.actionType.trim().lowercase()
    val text = step.instruction.lowercase()

    return when {
        action == "wash" -> washVisual()
        action == "chop" -> chopVisual()
        action == "steam" -> steamVisual()
        action == "boil" -> boilVisual()
        action == "stirfry" -> stirfryVisual()

        // Smart Vietnamese keyword inference for existing saved recipes
        containsAny(text, "hấp", "chưng", "cách thủy", "nồi hấp", "xửng") -> steamVisual()
        containsAny(
            text,
            "luộc", "chần", "trụng", "nấu canh", "đun sôi", "ninh", "hầm", "nấu cháo", "bỏ nước luộc", "vớt rau"
        ) -> boilVisual()
        containsAny(
            text,
            "thái", "cắt", "xắt", "băm", "gọt", "tước", "sơ chế", "ướp", "chia miếng"
        ) -> chopVisual()
        containsAny(
            text,
            "rửa", "ngâm", "vo gạo", "nhặt rau", "xả nước", "làm sạch"
        ) -> washVisual()
        containsAny(
            text,
            "xào", "áp chảo", "rán", "chiên", "đảo đều", "phi thơm", "trộn", "múc", "bày", "thưởng thức", "ăn kèm"
        ) -> stirfryVisual()

        // Sensible positional fallback by step index if instruction is very short
        step.stepIndex <= 1 -> washVisual()
        step.stepIndex == 2 -> boilVisual()
        else -> stirfryVisual()
    }
}

private fun containsAny(text: String, vararg keywords: String): Boolean =
    keywords.any { text.contains(it) }

private fun washVisual() = CookingStepVisual(
    drawableRes = R.drawable.img_step_wash_veggies,
    badgeLabel = "Rửa & ngâm sạch",
    contentDescription = "Minh họa bước rửa và ngâm sạch rau củ dưới vòi nước"
)

private fun chopVisual() = CookingStepVisual(
    drawableRes = R.drawable.img_step_chop_prep,
    badgeLabel = "Thái & sơ chế",
    contentDescription = "Minh họa bước thái rau củ và cắt thịt gọn gàng trên thớt"
)

private fun steamVisual() = CookingStepVisual(
    drawableRes = R.drawable.img_step_steam_meat,
    badgeLabel = "Hấp chín mềm",
    contentDescription = "Minh họa bước hấp thịt, cá với gừng hành trong xửng hấp"
)

private fun boilVisual() = CookingStepVisual(
    drawableRes = R.drawable.img_step_boil_soup,
    badgeLabel = "Luộc / Nấu canh",
    contentDescription = "Minh họa bước luộc rau bỏ nước hoặc nấu canh nhạt trên bếp"
)

private fun stirfryVisual() = CookingStepVisual(
    drawableRes = R.drawable.img_step_stirfry_serve,
    badgeLabel = "Xào nhanh / Bày món",
    contentDescription = "Minh họa bước đảo nhanh trên chảo ít dầu và bày món ăn ra bát"
)
