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
package org.jboss.netty.handler.codec.http;

import org.jboss.netty.buffer.ChannelBuffer;
import org.jboss.netty.buffer.ChannelBuffers;
import org.jboss.netty.channel.Channels;
import org.jboss.netty.handler.codec.embedder.CodecEmbedderException;
import org.jboss.netty.handler.codec.embedder.DecoderEmbedder;
import org.jboss.netty.handler.codec.embedder.EncoderEmbedder;
import org.junit.Test;

import static org.junit.Assert.*;

public class HttpContentEncoderTest {

    private static final class TestEncoder extends HttpContentEncoder {

        TestEncoder() {
        }

        TestEncoder(int maxPipelineDepth) {
            super(maxPipelineDepth);
        }

        @Override
        protected EncoderEmbedder<ChannelBuffer> newContentEncoder(
                HttpMessage msg, String acceptEncoding) throws Exception {
            return null;
        }

        @Override
        protected String getTargetContentEncoding(String acceptEncoding) throws Exception {
            return null;
        }
    }

    private static HttpRequest newRequest() {
        HttpRequest req = new DefaultHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.GET, "/");
        req.setHeader(HttpHeaders.Names.ACCEPT_ENCODING, "gzip");
        return req;
    }

    private static void assertRequestAccepted(DecoderEmbedder<Object> embedder) {
        assertTrue(embedder.offer(newRequest()));
        assertTrue(embedder.poll() instanceof HttpRequest);
    }

    private static void assertRequestRejected(DecoderEmbedder<Object> embedder, int maxPipelineDepth) {
        try {
            embedder.offer(newRequest());
            fail(CodecEmbedderException.class.getSimpleName() + " must be raised.");
        } catch (CodecEmbedderException e) {
            assertTrue(e.getCause() instanceof IllegalStateException);
            assertEquals("maxPipelineDepth exceeded: " + maxPipelineDepth, e.getCause().getMessage());
        }
        // The rejected request must not be forwarded.
        assertNull(embedder.poll());
    }

    @Test
    public void testPipelineDepthLimited() {
        DecoderEmbedder<Object> embedder = new DecoderEmbedder<Object>(new TestEncoder(2));
        assertRequestAccepted(embedder);
        assertRequestAccepted(embedder);

        assertRequestRejected(embedder, 2);

        embedder.finish();
    }

    @Test
    public void testDefaultPipelineDepthLimited() {
        DecoderEmbedder<Object> embedder = new DecoderEmbedder<Object>(new TestEncoder());
        for (int i = 0; i < HttpContentEncoder.DEFAULT_MAX_PIPELINE_DEPTH; i ++) {
            assertRequestAccepted(embedder);
        }

        // Without the limit an attacker could keep pipelining requests without
        // reading the responses and grow the queue without bound.
        for (int i = 0; i < 16; i ++) {
            assertRequestRejected(embedder, HttpContentEncoder.DEFAULT_MAX_PIPELINE_DEPTH);
        }

        embedder.finish();
    }

    @Test
    public void testCompressorDefaultPipelineDepthLimited() {
        DecoderEmbedder<Object> embedder = new DecoderEmbedder<Object>(new HttpContentCompressor());
        for (int i = 0; i < HttpContentEncoder.DEFAULT_MAX_PIPELINE_DEPTH; i ++) {
            assertRequestAccepted(embedder);
        }

        assertRequestRejected(embedder, HttpContentEncoder.DEFAULT_MAX_PIPELINE_DEPTH);

        embedder.finish();
    }

    @Test
    public void testCompressorPipelineDepthLimited() {
        DecoderEmbedder<Object> embedder = new DecoderEmbedder<Object>(new HttpContentCompressor(6, 15, 8, 2));
        assertRequestAccepted(embedder);
        assertRequestAccepted(embedder);

        assertRequestRejected(embedder, 2);

        embedder.finish();
    }

    @Test
    public void testPipelineDepthReleasedByResponse() {
        DecoderEmbedder<Object> embedder = new DecoderEmbedder<Object>(new HttpContentCompressor(6, 15, 8, 1));
        assertRequestAccepted(embedder);
        assertRequestRejected(embedder, 1);

        // Writing the response consumes the queued request ...
        Channels.write(
                embedder.getPipeline().getChannel(),
                new DefaultHttpResponse(HttpVersion.HTTP_1_1, HttpResponseStatus.OK));
        assertTrue(embedder.poll() instanceof HttpResponse);

        // ... so the next request is accepted again.
        assertRequestAccepted(embedder);
        assertRequestRejected(embedder, 1);

        embedder.finish();
    }

    @Test
    public void testChunksNotCountedAgainstPipelineDepth() {
        DecoderEmbedder<Object> embedder = new DecoderEmbedder<Object>(new TestEncoder(1));
        assertRequestAccepted(embedder);

        // Content of the in-flight request is not an additional pipelined request.
        for (int i = 0; i < 4; i ++) {
            assertTrue(embedder.offer(new DefaultHttpChunk(ChannelBuffers.wrappedBuffer(new byte[] { 1 }))));
            assertTrue(embedder.poll() instanceof HttpChunk);
        }

        assertRequestRejected(embedder, 1);

        embedder.finish();
    }

    @Test(expected = IllegalArgumentException.class)
    public void testZeroMaxPipelineDepthRejected() {
        new TestEncoder(0);
    }

    @Test(expected = IllegalArgumentException.class)
    public void testNegativeMaxPipelineDepthRejected() {
        new HttpContentCompressor(6, 15, 8, -1);
    }
}
