package io.github.stevdrey.monada;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import java.io.ByteArrayOutputStream;
import java.awt.image.BufferedImage;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.imageio.ImageIO;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfSystemProperty(named="integration",matches="true")
class GuidePeerTest {
    @Test void localWebRtcReceivesOnlyApprovedCanvasAndReleasesMedia() throws Exception {
        var active = new AtomicBoolean(true);
        try (var peer = new GuidePeer(active::get, true)) {
            var offer = peer.offer();
            assertTrue(offer.contains("H264/90000"));
            var body = JsonParser.parseString(peer.requestBody(offer, Mascot.ROKO)).getAsJsonObject();
            assertEquals("gpt-live-1.2", body.getAsJsonObject("session").get("model").getAsString());
            assertEquals("client", body.getAsJsonObject("session").getAsJsonObject("delegation").get("type").getAsString());
            assertEquals(offer, body.getAsJsonObject("transport").get("sdp").getAsString());
            var page = peer.page();
            String answer = (String) page.evaluate("""
                    async sdp => {
                      const remote = window.remote = new RTCPeerConnection();
                      const view = window.view = document.createElement('video');
                      view.muted = true;
                      remote.ontrack = ({track}) => {
                        if (track.kind === 'video') {
                          view.srcObject = new MediaStream([track]);
                          view.play();
                        }
                      };
                      remote.ondatachannel = ({channel}) => {
                        const start = () => channel.send('{"type":"session.started"}');
                        if (channel.readyState === 'open') start(); else channel.onopen = start;
                        channel.onmessage = e => {
                          if (JSON.parse(e.data).type === 'session.close')
                            channel.send('{"type":"session.closed"}');
                        };
                      };
                      await remote.setRemoteDescription({type:'offer',sdp});
                      remote.getTransceivers()[0].direction = 'sendrecv';
                      const h264 = RTCRtpReceiver.getCapabilities('video').codecs
                          .filter(codec => codec.mimeType === 'video/H264');
                      if (!h264.length) throw new Error('H.264 is required for visual guidance');
                      remote.getTransceivers()[1].setCodecPreferences(h264);
                      await remote.setLocalDescription(await remote.createAnswer());
                      if (remote.iceGatheringState !== 'complete') await new Promise(resolve => {
                        remote.onicegatheringstatechange = () => {
                          if (remote.iceGatheringState === 'complete') resolve();
                        };
                      });
                      return remote.localDescription.sdp;
                    }
                    """, offer);
            peer.answer(answer);
            for (int i=0;i<100 && !peer.tick(null).ready();i++) page.waitForTimeout(50);
            assertTrue(peer.tick(null).ready());
            assertEquals(0, page.evaluate("() => view.videoWidth"));
            var image = new BufferedImage(320,180,BufferedImage.TYPE_INT_RGB);
            for (int y=0;y<180;y++) for(int x=0;x<320;x++) image.setRGB(x,y,0x00ff00);
            var data = new ByteArrayOutputStream();
            ImageIO.write(image,"png",data);
            peer.tick(data.toByteArray());
            for (int i=0;i<60;i++) {
                peer.tick(null);
                if ((boolean)page.evaluate("""
                    () => {
                      if (!view.videoWidth || view.readyState < 2) return false;
                      const ctx = document.createElement('canvas').getContext('2d');
                      ctx.drawImage(view,0,0);
                      return ctx.getImageData(5,5,1,1).data[1] > 200;
                    }
                    """)) break;
                if (i == 59) fail("Synthetic green frame did not arrive");
                page.waitForTimeout(80);
            }
            active.set(false);
            assertThrows(java.io.IOException.class, () -> peer.tick(data.toByteArray()));
            page.waitForFunction("() => guide.closed()");
        }
    }
}
