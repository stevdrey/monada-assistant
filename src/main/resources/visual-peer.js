(() => {
    'use strict';
    const pc = new RTCPeerConnection();
    const audio = pc.addTransceiver('audio', {direction: 'sendrecv'});
    const video = pc.addTransceiver('video', {direction: 'sendonly'});
    const channel = pc.createDataChannel('oai-events');
    const speaker = new Audio();
    const canvas = document.createElement('canvas');
    const ctx = canvas.getContext('2d', {alpha: false});
    let ready = false, closed = false, stopped = false, lastTick = 0;
    let mic, track, transcript = '', changed = false;
    const send = event => channel.send(JSON.stringify(event));
    const report = content => send({type:'session.thinking.append', delegation_id:null,
                                    event_id:crypto.randomUUID(), content});
    function stop() {
        if (stopped) return;
        stopped = true;
        clearInterval(watchdog);
        mic?.stop();
        track?.stop();
        canvas.width = canvas.height = 1;
        video.sender.replaceTrack(null).catch(() => {});
        audio.sender.replaceTrack(null).catch(() => {});
        speaker.srcObject = null;
        if (ready && !closed && channel.readyState === 'open') send({type:'session.close'});
    }
    const watchdog = setInterval(() => {
        if (lastTick && performance.now() - lastTick > 1500) stop();
    }, 200);
    pc.onconnectionstatechange = () => {
        if (['failed','closed','disconnected'].includes(pc.connectionState)) stop();
    };
    pc.ontrack = ({track}) => {
        if (track.kind !== 'audio' || stopped) return;
        speaker.srcObject = new MediaStream([track]);
        speaker.play().catch(stop);
    };
    channel.onclose = stop;
    channel.onerror = stop;
    channel.onmessage = ({data}) => {
        try {
            const event = JSON.parse(data);
            switch (event.type) {
                case 'session.started': ready = true; break;
                case 'session.closed': closed = true; stop(); break;
                case 'error': stop(); break;
                case 'session.output_transcript.delta':
                    transcript = (transcript + event.delta).slice(-180);
                    changed = true;
                    break;
                case 'session.delegation.created':
                    send({type:'session.commentary.append', delegation_id:event.delegation.id,
                          event_id:crypto.randomUUID(), content:'Solo guía visual. No hay herramientas para ejecutar acciones.'});
                    break;
            }
        } catch { stop(); }
    };

    async function offer() {
        await pc.setLocalDescription(await pc.createOffer());
        if (pc.iceGatheringState !== 'complete') {
            await new Promise((resolve, reject) => {
                const timeout = setTimeout(() => reject(new Error('ICE timeout')), 10000);
                pc.onicegatheringstatechange = () => {
                    if (pc.iceGatheringState === 'complete') {
                        clearTimeout(timeout);
                        resolve();
                    }
                };
            });
        }
        const sdp = pc.localDescription.sdp;
        if (!/H264\/90000/i.test(sdp)) throw new Error('H264 unavailable');
        return sdp;
    }

    async function enable() {
        if (video.currentDirection !== 'sendonly' || audio.currentDirection !== 'sendrecv') {
            throw new Error('Missing media negotiation');
        }
        const stream = await Promise.race([
            navigator.mediaDevices.getUserMedia({audio:{echoCancellation:true}, video:false}),
            new Promise((_,reject) => setTimeout(() => reject(new Error('Microphone timeout')),5000))
        ]);
        mic = stream.getAudioTracks()[0];
        mic.enabled = false;
        mic.onended = stop;
        if (!await window.guideActive() || stopped) { mic.stop(); stop(); return; }
        await audio.sender.replaceTrack(mic);
        lastTick = performance.now();
    }

    // The only video source is a blank canvas populated with locally cleared PNGs.
    async function publish(png) {
        const bitmap = await createImageBitmap(new Blob([Uint8Array.from(atob(png), c => c.charCodeAt(0))],
                                                       {type:'image/png'}));
        try {
            if (!await window.guideActive() || stopped) { stop(); return; }
            if (!track) {
                canvas.width = bitmap.width;
                canvas.height = bitmap.height;
                track = canvas.captureStream(2).getVideoTracks()[0];
                track.contentHint = 'detail';
                await video.sender.replaceTrack(track);
                report('El usuario comparte una ventana revisada. Guiá un paso por vez.');
            }
            if (!await window.guideActive() || stopped) { stop(); return; }
            ctx.drawImage(bitmap, 0, 0, canvas.width, canvas.height);
            mic.enabled = true;
        } finally { bitmap.close(); }
    }

    window.guide = {
        offer,
        answer: sdp => pc.setRemoteDescription({type:'answer', sdp}),
        async tick(png) {
            if (stopped || !await window.guideActive()) { stop(); return null; }
            if (!ready) return {ready:false};
            if (!mic) await enable();
            lastTick = performance.now();
            if (png && !stopped) await publish(png);
            if (stopped) return null;
            const text = changed ? transcript : '';
            changed = false;
            return {ready:true, text};
        },
        stop,
        closed: () => closed
    };
})();
