package com.premiumnews.dashboard

import com.premiumnews.dashboard.worker.notificationText
import org.junit.Assert.assertEquals
import org.junit.Test

class NotificationTest {
    @Test fun summaryReplacesDescription() =
        assertEquals("Заголовок\n\nAI-резюме: Коротко.", notificationText("Заголовок", " Коротко. ", "Описание"))

    @Test fun descriptionWithoutSummary() =
        assertEquals("Заголовок\n\nОписание", notificationText("Заголовок", "", "Описание"))

    @Test fun titleOnly() {
        assertEquals("Заголовок", notificationText("Заголовок", "", ""))
        assertEquals("Заголовок", notificationText("Заголовок", "", "Заголовок"))
    }
}
