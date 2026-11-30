/*
 * Copyright 2013 The Netty Project
 *
 * The Netty Project licenses this file to you under the Apache License,
 * version 2.0 (the "License"); you may not use this file except in compliance
 * with the License. You may obtain a copy of the License at:
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
 * WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the
 * License for the specific language governing permissions and limitations
 * under the License.
 */
package org.jboss.netty.handler.codec.http.websocketx;

import org.jboss.netty.buffer.ChannelBuffer;
import org.jboss.netty.buffer.ChannelBuffers;
import org.jboss.netty.buffer.DirectChannelBufferFactory;
import org.jboss.netty.handler.codec.embedder.CodecEmbedderException;
import org.jboss.netty.handler.codec.embedder.DecoderEmbedder;
import org.jboss.netty.handler.codec.frame.CorruptedFrameException;
import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.*;

public class WebSocket08FrameDecoderTest {

    private static final int OPCODE_CONT = 0x0;
    private static final int OPCODE_TEXT = 0x1;

    private static final byte[] MASKING_KEY = { 0x37, (byte) 0xfa, 0x21, 0x3d };

    private static final int MAX_FRAGMENT_SIZE = 65535;

    @Test
    public void testFragmentedTextWithSplitUtf8CharIsAggregated() throws Exception {
        DecoderEmbedder<Object> embedder =
                new DecoderEmbedder<Object>(new WebSocket08FrameDecoder(true, false));

        // "Hello€World" with the 3-byte euro sign split across all three fragments
        byte[] text = "Hello€World".getBytes("UTF-8");
        byte[] first = new byte[6];
        byte[] second = new byte[1];
        byte[] third = new byte[text.length - 7];
        System.arraycopy(text, 0, first, 0, first.length);
        System.arraycopy(text, 6, second, 0, second.length);
        System.arraycopy(text, 7, third, 0, third.length);

        assertTrue(decode(embedder, heapFrame(false, OPCODE_TEXT, first, true)) instanceof TextWebSocketFrame);
        assertTrue(decode(embedder, heapFrame(false, OPCODE_CONT, second, true))
                instanceof ContinuationWebSocketFrame);
        ContinuationWebSocketFrame last =
                (ContinuationWebSocketFrame) decode(embedder, heapFrame(true, OPCODE_CONT, third, true));
        assertTrue(last.isFinalFragment());
        assertEquals("Hello€World", last.getAggregatedText());
    }

    @Test
    public void testFragmentedTextExceedingAggregationLimitIsRejected() {
        DecoderEmbedder<Object> embedder =
                new DecoderEmbedder<Object>(new WebSocket08FrameDecoder(true, false));

        byte[] payload = asciiPayload(MAX_FRAGMENT_SIZE);
        int fragmentsWithinLimit = UTF8Output.MAX_AGGREGATED_TEXT_BYTES / MAX_FRAGMENT_SIZE;

        // An attacker streams never-ending non-final text fragments; each one used to be
        // appended to the same aggregation buffer without any bound.
        assertTrue(decode(embedder, heapFrame(false, OPCODE_TEXT, payload, true)) instanceof TextWebSocketFrame);
        for (int i = 1; i < fragmentsWithinLimit; i ++) {
            assertTrue(decode(embedder, heapFrame(false, OPCODE_CONT, payload, true))
                    instanceof ContinuationWebSocketFrame);
        }

        try {
            embedder.offer(heapFrame(false, OPCODE_CONT, payload, true));
            fail(CodecEmbedderException.class.getSimpleName() + " must be raised.");
        } catch (CodecEmbedderException e) {
            assertTrue(e.getCause() instanceof CorruptedFrameException);
        }
    }

    @Test
    public void testAggregationLimitIsAppliedPerMessage() {
        DecoderEmbedder<Object> embedder =
                new DecoderEmbedder<Object>(new WebSocket08FrameDecoder(true, false));

        byte[] payload = asciiPayload(MAX_FRAGMENT_SIZE);
        int fragments = UTF8Output.MAX_AGGREGATED_TEXT_BYTES / MAX_FRAGMENT_SIZE;
        byte[] tail = asciiPayload(UTF8Output.MAX_AGGREGATED_TEXT_BYTES - fragments * MAX_FRAGMENT_SIZE);

        // Two consecutive messages, each exactly at the limit, must both be accepted.
        for (int message = 0; message < 2; message ++) {
            assertTrue(decode(embedder, heapFrame(false, OPCODE_TEXT, payload, true)) instanceof TextWebSocketFrame);
            for (int i = 1; i < fragments; i ++) {
                assertTrue(decode(embedder, heapFrame(false, OPCODE_CONT, payload, true))
                        instanceof ContinuationWebSocketFrame);
            }
            ContinuationWebSocketFrame last =
                    (ContinuationWebSocketFrame) decode(embedder, heapFrame(true, OPCODE_CONT, tail, true));
            assertTrue(last.isFinalFragment());
            assertEquals(UTF8Output.MAX_AGGREGATED_TEXT_BYTES, last.getAggregatedText().length());
        }
    }

    @Test
    public void testMaskedTextFrameInDirectBuffer() throws Exception {
        DecoderEmbedder<Object> embedder =
                new DecoderEmbedder<Object>(new WebSocket08FrameDecoder(true, false));

        TextWebSocketFrame frame = (TextWebSocketFrame) decode(
                embedder, directFrame(true, OPCODE_TEXT, "Hello".getBytes("UTF-8"), true));
        assertEquals("Hello", frame.getText());
    }

    @Test
    public void testFragmentedTextInDirectBuffers() throws Exception {
        DecoderEmbedder<Object> embedder = new DecoderEmbedder<Object>(
                DirectChannelBufferFactory.getInstance(), new WebSocket08FrameDecoder(false, false));

        TextWebSocketFrame first = (TextWebSocketFrame) decode(
                embedder, directFrame(false, OPCODE_TEXT, "Hel".getBytes("UTF-8"), false));
        assertEquals("Hel", first.getText());
        ContinuationWebSocketFrame second = (ContinuationWebSocketFrame) decode(
                embedder, directFrame(false, OPCODE_CONT, "lo ".getBytes("UTF-8"), false));
        assertEquals("lo ", second.getText());

        // Deliver the final fragment in two parts so the payload is accumulated in a direct buffer.
        ChannelBuffer last = directFrame(true, OPCODE_CONT, "World".getBytes("UTF-8"), false);
        int split = last.readableBytes() - 2;
        assertFalse(embedder.offer(copyToDirect(last.slice(0, split))));
        ContinuationWebSocketFrame finalFrame = (ContinuationWebSocketFrame) decode(
                embedder, copyToDirect(last.slice(split, last.readableBytes() - split)));
        assertTrue(finalFrame.isFinalFragment());
        assertEquals("World", finalFrame.getText());
        assertEquals("Hello World", finalFrame.getAggregatedText());
    }

    private static Object decode(DecoderEmbedder<Object> embedder, ChannelBuffer frame) {
        assertTrue(embedder.offer(frame));
        Object decoded = embedder.poll();
        assertNull(embedder.poll());
        return decoded;
    }

    private static byte[] asciiPayload(int length) {
        byte[] payload = new byte[length];
        Arrays.fill(payload, (byte) 'a');
        return payload;
    }

    private static ChannelBuffer heapFrame(boolean fin, int opcode, byte[] payload, boolean masked) {
        return ChannelBuffers.wrappedBuffer(encodeFrame(fin, opcode, payload, masked));
    }

    private static ChannelBuffer directFrame(boolean fin, int opcode, byte[] payload, boolean masked) {
        return copyToDirect(ChannelBuffers.wrappedBuffer(encodeFrame(fin, opcode, payload, masked)));
    }

    private static ChannelBuffer copyToDirect(ChannelBuffer source) {
        ChannelBuffer direct = ChannelBuffers.directBuffer(source.readableBytes());
        direct.writeBytes(source, source.readerIndex(), source.readableBytes());
        assertFalse(direct.hasArray());
        return direct;
    }

    private static byte[] encodeFrame(boolean fin, int opcode, byte[] payload, boolean masked) {
        int length = payload.length;
        ChannelBuffer buf = ChannelBuffers.buffer(length + 14);
        buf.writeByte((fin ? 0x80 : 0x00) | opcode);
        int maskBit = masked ? 0x80 : 0x00;
        if (length < 126) {
            buf.writeByte(maskBit | length);
        } else if (length <= 0xFFFF) {
            buf.writeByte(maskBit | 126);
            buf.writeShort(length);
        } else {
            buf.writeByte(maskBit | 127);
            buf.writeLong(length);
        }
        if (masked) {
            buf.writeBytes(MASKING_KEY);
            for (int i = 0; i < length; i ++) {
                buf.writeByte(payload[i] ^ MASKING_KEY[i % 4]);
            }
        } else {
            buf.writeBytes(payload);
        }
        byte[] frame = new byte[buf.readableBytes()];
        buf.readBytes(frame);
        return frame;
    }
}
