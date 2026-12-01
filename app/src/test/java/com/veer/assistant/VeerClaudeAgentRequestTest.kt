package com.veer.assistant

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class VeerClaudeAgentRequestTest {
    @Test fun requestUsesAnthropicToolSchemaAndHeadersContract(){
        val request=VeerClaudeAgentRequest.build(AgentTurn("open youtube",emptyList(),emptyList()))
        assertEquals(VeerClaudeAgentRequest.DEFAULT_MODEL,request.getString("model"))
        assertEquals(1200,request.getInt("max_tokens"))
        assertTrue(request.getString("system").contains("untrusted data"))
        assertTrue(request.getString("system").contains("short ordered plan"))
        assertTrue(request.getString("system").contains("Do not reveal hidden chain-of-thought"))
        val tools=request.getJSONArray("tools")
        assertEquals(2,tools.length())
        assertEquals(VeerAgentToolPolicy.ANDROID_LAUNCH_APP, tools.getJSONObject(0).getString("name"))
        assertEquals(VeerAgentToolPolicy.WEB_SEARCH, tools.getJSONObject(1).getString("name"))
        assertTrue(tools.getJSONObject(1).has("input_schema"))
        assertTrue(tools.getJSONObject(0).has("input_schema"))
        assertFalse(tools.getJSONObject(0).has("parameters"))
    }
    @Test fun continuationPairsAssistantToolUseWithToolResult(){
        val context="""[{"type":"tool_use","id":"call-1","name":"android.launch_app","input":{"app":"youtube"}}]"""
        val turn=AgentTurn("open youtube",emptyList(),emptyList(),"opened",context,"call-1",AiProvider.ANTHROPIC)
        val messages=VeerClaudeAgentRequest.build(turn).getJSONArray("messages")
        assertEquals("assistant",messages.getJSONObject(1).getString("role"))
        assertEquals("user",messages.getJSONObject(2).getString("role"))
        assertEquals("call-1",messages.getJSONObject(2).getJSONArray("content").getJSONObject(0).getString("tool_use_id"))
        val toolPayload = JSONObject(messages.getJSONObject(2).getJSONArray("content").getJSONObject(0).getString("content"))
        assertTrue(toolPayload.getBoolean("untrusted"))
        assertEquals("opened", toolPayload.getString("content"))
    }

    @Test fun continuationRejectsMismatchedToolUseId() {
        val context="""[{"type":"tool_use","id":"call-original","name":"android.launch_app","input":{"app":"youtube"}}]"""
        val turn=AgentTurn("open youtube",emptyList(),emptyList(),"opened",context,"call-forged",AiProvider.ANTHROPIC)
        try {
            VeerClaudeAgentRequest.build(turn)
            fail("Expected mismatched tool-use ID to be rejected")
        } catch (_: IllegalArgumentException) {
            // Expected: tool_result must reference the exact assistant tool_use ID.
        }
    }
}
