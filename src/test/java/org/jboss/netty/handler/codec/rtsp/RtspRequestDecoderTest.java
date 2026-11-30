/*
 * Copyright 2026 The Netty Project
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
package org.jboss.netty.handler.codec.rtsp;

import org.jboss.netty.buffer.ChannelBuffers;
import org.jboss.netty.handler.codec.embedder.CodecEmbedderException;
import org.jboss.netty.handler.codec.embedder.DecoderEmbedder;
import org.jboss.netty.handler.codec.http.HttpRequest;
import org.jboss.netty.util.CharsetUtil;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Tests for {@link RtspRequestDecoder}, including the method-token smuggling fix for
 * CVE-2026-93565: a control byte appended to a standard method token must make the request
 * fail to decode instead of being normalized into the cached method.
 */
public class RtspRequestDecoderTest {

    @Test
    public void testDecodesPlayRequest() {
        DecoderEmbedder<Object> embedder = new DecoderEmbedder<Object>(new RtspRequestDecoder());
        byte[] data = ("PLAY rtsp://172.20.184.218:554/stream RTSP/1.0\r\n"
                + "CSeq: 1\r\n\r\n").getBytes(CharsetUtil.ISO_8859_1);
        embedder.offer(ChannelBuffers.wrappedBuffer(data));

        HttpRequest req = (HttpRequest) embedder.poll();
        assertNotNull(req);
        assertSame(RtspMethods.PLAY, req.getMethod());
        assertEquals("rtsp://172.20.184.218:554/stream", req.getUri());
        assertEquals(RtspVersions.RTSP_1_0, req.getProtocolVersion());
        assertNull(embedder.poll());
    }

    @Test
    public void testRejectsTrailingNulInMethodName() {
        assertRejected("PLAY\u0000 rtsp://172.20.184.218:554/stream RTSP/1.0\r\n"
                + "CSeq: 1\r\n\r\n");
    }

    @Test
    public void testRejectsTrailingControlByteInMethodName() {
        assertRejected("SETUP\u0001 rtsp://172.20.184.218:554/stream RTSP/1.0\r\n"
                + "CSeq: 1\r\n\r\n");
        assertRejected("TEARDOWN\u007f rtsp://172.20.184.218:554/stream RTSP/1.0\r\n"
                + "CSeq: 1\r\n\r\n");
    }

    private static void assertRejected(String request) {
        byte[] data = request.getBytes(CharsetUtil.ISO_8859_1);
        DecoderEmbedder<Object> embedder = new DecoderEmbedder<Object>(new RtspRequestDecoder());
        try {
            embedder.offer(ChannelBuffers.wrappedBuffer(data));
            fail("Expected CodecEmbedderException but decoded: " + embedder.poll());
        } catch (CodecEmbedderException e) {
            assertTrue("expected IllegalArgumentException but was: " + e.getCause(),
                    e.getCause() instanceof IllegalArgumentException);
        }
    }
}
