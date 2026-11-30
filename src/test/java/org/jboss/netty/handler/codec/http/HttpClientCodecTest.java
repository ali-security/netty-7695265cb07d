/*
 * Copyright 2012 The Netty Project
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

import static org.junit.Assert.*;

import org.jboss.netty.buffer.ChannelBuffer;
import org.jboss.netty.buffer.ChannelBuffers;
import org.jboss.netty.handler.codec.PrematureChannelClosureException;
import org.jboss.netty.handler.codec.embedder.CodecEmbedderException;
import org.jboss.netty.handler.codec.embedder.DecoderEmbedder;
import org.jboss.netty.handler.codec.embedder.EncoderEmbedder;
import org.jboss.netty.util.CharsetUtil;
import org.junit.Test;

public class HttpClientCodecTest {

    private static final String RESPONSE = "HTTP/1.0 200 OK\r\n" + "Date: Fri, 31 Dec 1999 23:59:59 GMT\r\n" + "Content-Type: text/html\r\n" + "Content-Length: 28\r\n" + "\r\n"
            + "<html><body></body></html>\r\n";
    private static final String INCOMPLETE_CHUNKED_RESPONSE = "HTTP/1.1 200 OK\r\n" + "Content-Type: text/plain\r\n" + "Transfer-Encoding: chunked\r\n" + "\r\n"
            +"5\r\n" + "first\r\n" + "6\r\n" + "second\r\n" + "0\r\n";
    private static final String CHUNKED_RESPONSE = INCOMPLETE_CHUNKED_RESPONSE + "\r\n";

    @Test
    public void testFailsNotOnRequestResponse() {
        HttpClientCodec codec = new HttpClientCodec(4096, 8192, 8192, true);
        DecoderEmbedder<ChannelBuffer> decoder = new DecoderEmbedder<ChannelBuffer>(codec);
        EncoderEmbedder<ChannelBuffer> encoder = new EncoderEmbedder<ChannelBuffer>(codec);

        encoder.offer(new DefaultHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.GET, "http://localhost/"));
        decoder.offer(ChannelBuffers.copiedBuffer(RESPONSE, CharsetUtil.ISO_8859_1));

        encoder.finish();
        decoder.finish();

    }

    @Test
    public void testFailsNotOnRequestResponseChunked() {
        HttpClientCodec codec = new HttpClientCodec(4096, 8192, 8192, true);
        DecoderEmbedder<ChannelBuffer> decoder = new DecoderEmbedder<ChannelBuffer>(codec);
        EncoderEmbedder<ChannelBuffer> encoder = new EncoderEmbedder<ChannelBuffer>(codec);

        encoder.offer(new DefaultHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.GET, "http://localhost/"));
        decoder.offer(ChannelBuffers.copiedBuffer(CHUNKED_RESPONSE, CharsetUtil.ISO_8859_1));

        encoder.finish();
        decoder.finish();

    }

    @Test
    public void testFailsOnMissingResponse() {
        HttpClientCodec codec = new HttpClientCodec(4096, 8192, 8192, true);
        EncoderEmbedder<ChannelBuffer> encoder = new EncoderEmbedder<ChannelBuffer>(codec);

        encoder.offer(new DefaultHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.GET, "http://localhost/"));

        try {
            encoder.finish();
            fail();
        } catch (CodecEmbedderException e) {
            assertTrue(e.getCause() instanceof PrematureChannelClosureException);
        }

    }

    @Test
    public void testFailsOnIncompleteChunkedResponse() {
        HttpClientCodec codec = new HttpClientCodec(4096, 8192, 8192, true);
        DecoderEmbedder<ChannelBuffer> decoder = new DecoderEmbedder<ChannelBuffer>(codec);

        EncoderEmbedder<ChannelBuffer> encoder = new EncoderEmbedder<ChannelBuffer>(codec);

        encoder.offer(new DefaultHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.GET, "http://localhost/"));
        decoder.offer(ChannelBuffers.copiedBuffer(INCOMPLETE_CHUNKED_RESPONSE, CharsetUtil.ISO_8859_1));

        try {
            encoder.finish();
            decoder.finish();
            fail();
        } catch (CodecEmbedderException e) {
            assertTrue(e.getCause() instanceof PrematureChannelClosureException);
        }

    }

    @Test
    public void testInformationalResponseKeepsPairsInSync() {
        String data = "HTTP/1.1 102 Processing\r\n" +
                "Status-URI: Status-URI:http://status.com; 404\r\n" +
                "\r\n" +
                "HTTP/1.1 200 OK\r\n" +
                "Content-Length: 5\r\n" +
                "\r\n"; // No contents; we're responding to a HEAD request.
        String data2 = "HTTP/1.1 200 OK\r\n" +
                "Content-Length: 8\r\n" +
                "\r\n" +
                "12345678";
        HttpClientCodec codec = new HttpClientCodec();
        DecoderEmbedder<Object> decoder = new DecoderEmbedder<Object>(codec);
        EncoderEmbedder<ChannelBuffer> encoder = new EncoderEmbedder<ChannelBuffer>(codec);

        assertTrue(encoder.offer(new DefaultHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.HEAD, "/")));
        assertNotNull(encoder.poll());
        assertNull(encoder.poll());

        assertTrue(decoder.offer(ChannelBuffers.copiedBuffer(data, CharsetUtil.ISO_8859_1)));
        HttpResponse res = (HttpResponse) decoder.poll();
        assertSame(HttpVersion.HTTP_1_1, res.getProtocolVersion());
        assertEquals(HttpResponseStatus.PROCESSING, res.getStatus());
        assertFalse(res.isChunked());
        assertEquals(0, res.getContent().readableBytes());

        res = (HttpResponse) decoder.poll();
        assertSame(HttpVersion.HTTP_1_1, res.getProtocolVersion());
        assertEquals(HttpResponseStatus.OK, res.getStatus());
        // If it had not been a HEAD request, server *would* have sent 5 bytes of contents...
        assertEquals(5, HttpHeaders.getContentLength(res));
        // ... but it is a HEAD request, so we get zero bytes.
        assertFalse(res.isChunked());
        assertEquals(0, res.getContent().readableBytes());
        assertNull(decoder.poll());

        assertTrue(encoder.offer(new DefaultHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.GET, "/")));
        assertNotNull(encoder.poll());
        assertNull(encoder.poll());

        assertTrue(decoder.offer(ChannelBuffers.copiedBuffer(data2, CharsetUtil.ISO_8859_1)));
        res = (HttpResponse) decoder.poll();
        assertSame(HttpVersion.HTTP_1_1, res.getProtocolVersion());
        assertEquals(HttpResponseStatus.OK, res.getStatus());
        assertFalse(res.isChunked());
        assertEquals("12345678", res.getContent().toString(CharsetUtil.ISO_8859_1));
        assertNull(decoder.poll());

        assertFalse(decoder.finish());
    }

    @Test
    public void testInformationalFollowedByResponse() {
        HttpClientCodec codec = new HttpClientCodec();
        DecoderEmbedder<Object> decoder = new DecoderEmbedder<Object>(codec);
        EncoderEmbedder<ChannelBuffer> encoder = new EncoderEmbedder<ChannelBuffer>(codec);

        assertTrue(encoder.offer(new DefaultHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.GET, "/1")));
        assertNotNull(encoder.poll());
        assertNull(encoder.poll());

        assertTrue(encoder.offer(new DefaultHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.HEAD, "/2")));
        assertNotNull(encoder.poll());
        assertNull(encoder.poll());

        String responseStr =
                "HTTP/1.1 103 Early Hints\r\n\r\n" + // Early response to first GET request
                "HTTP/1.1 200 OK\r\nContent-Length: 5\r\n\r\nhello" + // Actual response to first GET request
                "HTTP/1.1 200 OK\r\n\r\n"; // Body-less response to second HEAD request
        assertTrue(decoder.offer(ChannelBuffers.copiedBuffer(responseStr, CharsetUtil.US_ASCII)));

        // Response 1: Early hints to first GET request.
        HttpResponse response = (HttpResponse) decoder.poll();
        assertEquals(103, response.getStatus().getCode());
        assertFalse(response.isChunked());
        assertEquals(0, response.getContent().readableBytes());

        // Response 2: Actual response, with contents, to first GET request.
        response = (HttpResponse) decoder.poll();
        assertEquals(HttpResponseStatus.OK, response.getStatus());
        assertEquals(5, HttpHeaders.getContentLength(response));
        assertFalse(response.isChunked());
        assertEquals("hello", response.getContent().toString(CharsetUtil.US_ASCII));

        // Response 3: Actual response, with no contents, to second HEAD request.
        response = (HttpResponse) decoder.poll();
        assertEquals(HttpResponseStatus.OK, response.getStatus());
        assertFalse(response.isChunked());
        assertEquals(0, response.getContent().readableBytes());

        assertNull(decoder.poll());
        assertFalse(decoder.finish());
    }
}
