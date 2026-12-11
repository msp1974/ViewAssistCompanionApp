package com.msp1974.vacompanion.satellite

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

internal class PipelineMicrophone(
    private val scope: CoroutineScope,
    private val frames: Flow<ShortArray>,
    private val negotiated: Boolean,
    waitsForRun: Boolean = true,
    private val release: () -> Unit,
    private val sendFrame: (ShortArray) -> Unit,
    private val onFrameSent: (ShortArray) -> Unit,
    private val onInputLost: () -> Unit,
) {
    private var job: Job? = null
    private var closed = false
    private var runSent = !waitsForRun
    @Volatile private var transcribeReceived = false

    val allowsContinuation get() = !negotiated || transcribeReceived

    @Synchronized
    fun sendRun(sendPackets: () -> Unit, listen: () -> Unit) {
        if (closed) return
        sendPackets()
        runSent = true
        if (negotiated || transcribeReceived) listen()
    }

    @Synchronized
    fun transcribe(listen: () -> Unit) {
        if (closed) return
        transcribeReceived = true
        if (runSent && !negotiated) listen()
    }

    @Synchronized
    fun start() {
        if (closed || !runSent || job != null) return
        job = scope.launch(Dispatchers.Default) {
            try {
                frames.collect { frame ->
                    synchronized(this@PipelineMicrophone) {
                        if (!closed) sendFrame(frame)
                    }
                    onFrameSent(frame)
                }
            } finally {
                // A negotiated stream that loses capture cannot resume with a gap in its PCM.
                if (negotiated && synchronized(this@PipelineMicrophone) { !closed }) onInputLost()
            }
        }
    }

    @Synchronized
    fun close() {
        if (closed) return
        closed = true
        job?.cancel()
        release()
    }
}
