package io.github.stevdrey.monada;

import com.google.gson.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import java.util.function.Consumer;
import static org.junit.jupiter.api.Assertions.*;

class LiveProtocolTest implements LiveProtocol.Events {
    private final List<JsonObject> sent = new ArrayList<>();
    private final LiveProtocol protocol = new LiveProtocol(this::capture, this,
            pcm -> capture(LiveProtocol.audioEvent(pcm)));

    private void capture(String raw) { sent.add(JsonParser.parseString(raw).getAsJsonObject()); }
    private byte[] playback;
    private String caption;
    private int ready, ended, proposed, limits;
    private Command command;
    private Consumer<String> completion;
    private Consumer<byte[]> approval;

    @Override public void reviewBlender(Consumer<byte[]> reply) { approval = reply; }

    @Override public void ready() { ready++; }
    @Override public void audio(byte[] data) { playback = data; }
    @Override public void audioLimited() { limits++; }
    @Override public void caption(boolean user, String text) { caption = text; }
    @Override public void ended(String text) { ended++; }
    @Override public void propose(Command next, Consumer<String> result) {
        proposed++;
        command = next;
        completion = result;
    }

    private void start() {
        protocol.start(Mascot.ROKO);
        protocol.accept("""
                {"type":"session.started","session":{"id":"live_test"}}
                """);
    }

    private void call(String name,String action,String value) {
        protocol.accept("""
                {"type":"response.event","delegation_id":"d1","event":{"type":"response.created","response":{"id":"r1"}}}
                """);
        String args = new Gson().toJson(Map.of("action",action,"value",value));
        protocol.accept("""
                {"type":"response.event","delegation_id":"d1","event":{"type":"response.output_item.done",
                "item":{"type":"function_call","name":"%s","call_id":"c1","arguments":%s}}}
                """.formatted(name,new Gson().toJson(args)));
    }

    @Test void usesSelectedNameInSessionInstructions() {
        for (var mascot : Mascot.values()) {
            var messages = new ArrayList<String>();
            new LiveProtocol(messages::add, this, pcm -> fail()).start(mascot);
            var session = JsonParser.parseString(messages.getFirst()).getAsJsonObject().getAsJsonObject("session");
            assertTrue(session.get("instructions").getAsString().contains("Sos " + mascot.displayName + ","));
        }
    }

    @Test void streamsOnlyWhileReady() {
        protocol.start(Mascot.ROKO);
        var session = sent.getFirst().getAsJsonObject("session");
        assertEquals("gpt-live-1.2",session.get("model").getAsString());
        assertEquals(24000,session.getAsJsonObject("audio").getAsJsonObject("format").get("rate").getAsInt());
        assertFalse(session.getAsJsonObject("delegation").getAsJsonObject("responses").get("parallel_tool_calls").getAsBoolean());
        var input = new byte[]{1,2};
        protocol.microphone(input);
        assertEquals(1,sent.size());
        protocol.accept("{\"type\":\"session.started\"}");
        assertEquals(1,ready);
        protocol.microphone(input);
        assertEquals("AQI=",sent.getLast().get("audio").getAsString());
        protocol.accept("{\"type\":\"session.output_audio.delta\",\"delta\":\"AwQ=\"}");
        assertArrayEquals(new byte[]{3,4},playback);
        protocol.accept("{\"type\":\"session.input_transcript.delta\",\"delta\":\"abre el editor\"}");
        assertEquals("abre el editor",caption);
        assertEquals(0,proposed);
        protocol.close();
        protocol.microphone(input);
        protocol.close();
        assertEquals(3,sent.size());
        assertEquals("session.close",sent.getLast().get("type").getAsString());
        protocol.accept("{\"type\":\"session.closed\"}");
        assertEquals(1,ended);
    }

    @Test void audioThrottleAllowsClassCuesAndStopsOnPersistentRejection() {
        start();
        String error = """
                {"type":"error","error":{"code":"input_audio_rate_limit_exceeded","param":"audio"}}
                """;
        protocol.accept(error);
        assertEquals(1, limits);
        assertEquals(0, ended);
        protocol.classCue("Cabina");
        assertEquals("session.commentary.append", sent.getLast().get("type").getAsString());
        protocol.accept(error);
        protocol.accept(error);
        protocol.accept(error);
        assertEquals(3, limits);
        assertEquals(1, ended);
    }

    @Test void proposesOnceAndReturnsOnlyAfterDecision() {
        start();
        call("desktop_action","NOTE","Hola mundo");
        call("desktop_action","NOTE","Otra nota");
        assertEquals(new Command(Command.Action.NOTE,"Hola mundo"),command);
        assertEquals(1,proposed);
        assertEquals(1,sent.size());
        completion.accept("Cancelado");
        completion.accept("Otro resultado");
        assertEquals(3,sent.size());
        assertEquals("response.item.create",sent.get(1).get("type").getAsString());
        var output = sent.get(1).getAsJsonObject("item");
        assertEquals("function_call_output",output.get("type").getAsString());
        assertEquals("c1",output.get("call_id").getAsString());
        assertEquals("Cancelado",output.get("output").getAsString());
        assertEquals("response.create",sent.getLast().get("type").getAsString());
    }

    @Test void rejectsOutOfScopeTools() {
        start();
        call("shell","DISK","");
        assertEquals(0,proposed);
        assertEquals(3,sent.size());
    }

    @Test void voiceClassUsesBoundedCommandsAndNarratesWhileConnected() {
        start();
        String tool = sent.getFirst().toString();
        assertTrue(tool.contains("CLASS_WATCH"));
        assertFalse(tool.contains("PLANE_START"));
        call("desktop_action","CLASS_WATCH","");
        assertEquals(Command.Action.CLASS_WATCH,command.action());
        completion.accept("Demostración en curso");
        protocol.classCue("Fuselaje");
        var cue = sent.getLast();
        assertEquals("session.commentary.append",cue.get("type").getAsString());
        assertTrue(cue.get("delegation_id").isJsonNull());
        assertTrue(cue.get("content").getAsString().contains("Fuselaje"));
        protocol.close();
        protocol.classCue("Late cue");
        assertEquals("session.close",sent.getLast().get("type").getAsString());
    }

    @Test void viewOnlySendsApprovedFrameOnce() {
        start();
        call("desktop_action","CLASS_VIEW","");
        assertNotNull(approval);
        assertEquals(1,sent.size());
        assertEquals(0,proposed);
        approval.accept(new byte[]{1,2});
        approval.accept(new byte[]{3,4});
        assertEquals(3,sent.size());
        var item = sent.get(1).getAsJsonObject("item");
        assertEquals("function_call_output",item.get("type").getAsString());
        var image = item.getAsJsonArray("output").get(1).getAsJsonObject();
        assertEquals("input_image",image.get("type").getAsString());
        assertEquals("data:image/png;base64,AQI=",image.get("image_url").getAsString());
    }

    @Test void cancellationAndLateApprovalDoNotSendPixels() {
        start();
        call("desktop_action","CLASS_VIEW","");
        approval.accept(null);
        approval.accept(new byte[]{1,2});
        assertFalse(sent.get(1).toString().contains("image_url"));
        protocol.close();
        protocol.inspectBlender(new byte[]{1,2});
        assertEquals("session.close",sent.getLast().get("type").getAsString());
    }

    @Test void staleVoiceRequestCannotSendAfterClose() {
        start();
        call("desktop_action","CLASS_VIEW","");
        protocol.close();
        approval.accept(new byte[]{1,2});
        assertEquals(2,sent.size());
    }

    @Test void panelImageIsAnExplicitUserMessage() {
        start();
        protocol.inspectBlender(new byte[]{1,2});
        var item = sent.get(1).getAsJsonObject("item");
        assertEquals("user",item.get("role").getAsString());
        assertEquals("input_image",item.getAsJsonArray("content").get(1).getAsJsonObject().get("type").getAsString());
        assertEquals("response.create",sent.getLast().get("type").getAsString());
    }

    @Test void userCannotNameAnotherWindowThroughTheVisionTool() {
        start();
        call("desktop_action","CLASS_VIEW","Terminal");
        assertNull(approval);
        assertEquals(0,proposed);
    }

    @Test void rejectsCodeInSpokenLessonRequests() {
        start();
        call("desktop_action","CLASS_WATCH","--python bad.py");
        assertEquals(0,proposed);
    }

    @Test void airplaneSessionNarratesOnlyConfirmedStepsAndRejectsUnrelatedActions() {
        protocol.start(Mascot.ROKO, true);
        var config = sent.getFirst().getAsJsonObject("session");
        assertEquals("gpt-live-1.2", config.get("model").getAsString());
        var tools = config.getAsJsonObject("delegation").getAsJsonObject("responses").getAsJsonArray("tools");
        var actions = tools.get(0).getAsJsonObject().getAsJsonObject("parameters")
                .getAsJsonObject("properties").getAsJsonObject("action").getAsJsonArray("enum");
        assertEquals(3, actions.size());
        for (var action : actions) assertTrue(action.getAsString().startsWith("PLANE_"));
        protocol.explainStep("too early");
        assertEquals(1,sent.size());
        protocol.accept("{\"type\":\"session.started\"}");
        protocol.explainStep("1/6 Fuselaje");
        var explanation = sent.getLast();
        assertEquals("session.thinking.append",explanation.get("type").getAsString());
        assertTrue(explanation.get("delegation_id").isJsonNull());
        assertTrue(explanation.get("content").getAsString().contains("Fuselaje"));
        call("desktop_action","SEARCH","example");
        assertEquals(0,proposed);
        protocol.close();
        protocol.explainStep("too late");
        assertEquals("session.close",sent.getLast().get("type").getAsString());
    }

    @Test void spokenStepRequiresApprovalAndReturnsTheBlenderResult() {
        protocol.start(Mascot.MUNA, true);
        protocol.accept("{\"type\":\"session.started\"}");
        call("desktop_action","PLANE_NEXT","");
        assertEquals(Command.Action.PLANE_NEXT,command.action());
        assertEquals(1,sent.size());
        completion.accept("2/6 Cabina");
        assertEquals("2/6 Cabina",sent.get(1).getAsJsonObject("item").get("output").getAsString());
    }

    @Test void rejectsInjectedArguments() {
        start();
        call("desktop_action","FILES","--open");
        assertEquals(0,proposed);
    }

    @Test void lateResultsDoNotRestartSession() {
        start();
        call("desktop_action","LESSON","");
        protocol.close();
        completion.accept("listo");
        assertEquals(2,sent.size());
    }
    @Test void uncorrelatedEventsDoNotInterruptAudio() {
        start();
        protocol.accept("""
                {"type":"response.event","delegation_id":null,"event":{"type":"response.output_text.delta","delta":"OK"}}
                """);
        protocol.microphone(new byte[]{1,2});
        assertEquals(2,sent.size());
        assertEquals(0,ended);
    }
}
