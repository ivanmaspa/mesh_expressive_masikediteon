package ru.mesh.expressive.feature.cdz

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Test

class CdzAiTablePromptTest {

    @Test
    fun promptIncludesTableEmbeddedInQuestionElements() {
        val task = tableTask()
        val prompt = buildCdzPromptText(
            title = "Таблица",
            tasks = listOf(task),
            mode = CdzPromptMode.NORMAL,
            copiedImagesCount = 0,
            failedImageLinks = emptyList(),
            imageTagsByTask = emptyMap(),
        )

        assertTrue(prompt.contains("Предмет"))
        assertTrue(prompt.contains("Балл"))
        assertTrue(prompt.contains("Математика"))
        assertTrue(prompt.contains("[ПОЛЕ ВВОДА 1,1]"))
    }

    @Test
    fun scriptPromptIncludesCoordinatesForEveryTableInputCell() {
        val prompt = buildCdzPromptText(
            title = "Таблица",
            tasks = listOf(tableTask()),
            mode = CdzPromptMode.SCRIPT,
            copiedImagesCount = 0,
            failedImageLinks = emptyList(),
            imageTagsByTask = emptyMap(),
        )

        assertTrue(prompt.contains("\"1,1\": \"<ответ>\""))
    }

    private fun tableTask(): CdzTask {
        val table = JSONObject()
            .put("rows", 2)
            .put("columns", 2)
            .put("columnHeaders", true)
            .put("rowHeaders", false)
            .put(
                "cells",
                JSONObject()
                    .put("0", JSONObject().put("0", "Предмет").put("1", "Балл"))
                    .put("1", JSONObject().put("0", "Математика").put("1", "")),
            )
        val question = JSONArray().put(
            JSONObject().put(
                "content",
                JSONArray().put(JSONObject().put("table", table)),
            ),
        )
        val answer = JSONObject()
            .put("@answer_type", "answer/table")
            .put(
                "cell_types",
                JSONObject().put(
                    "1",
                    JSONObject().put("0", "STATIC").put("1", "INPUT"),
                ),
            )

        return CdzTask(
            id = 1L,
            group = 0,
            order = 0,
            type = "answer/table",
            question = question,
            answer = answer,
            serverAnswer = null,
        )
    }
}
