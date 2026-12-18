package com.companionapp.core

import kotlin.test.Test
import kotlin.test.assertEquals

class ModelNamesTest {
    @Test fun trialModelsHaveFriendlyNames() {
        assertEquals("GLM 5.3 Flash", ModelNames.friendly("z-ai/glm-5.3-flash"))
        assertEquals("DeepSeek V4.1 Flash", ModelNames.friendly("deepseek/deepseek-v4.1-flash-1214"))
        assertEquals("DeepSeek V4 Pro", ModelNames.friendly("deepseek/deepseek-v4-pro-0813"))
    }

    @Test fun otherModelsReadAsWordsAndBlankStaysBlank() {
        assertEquals("Kimi K3.1 Pro", ModelNames.friendly("moonshotai/kimi-k3.1-pro"))
        assertEquals("", ModelNames.friendly(" "))
    }
}
