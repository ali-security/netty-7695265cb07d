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

import org.jboss.netty.buffer.ChannelBuffer;
import org.jboss.netty.buffer.ChannelBuffers;
import org.jboss.netty.handler.codec.embedder.CodecEmbedderException;
import org.jboss.netty.handler.codec.embedder.DecoderEmbedder;
import org.jboss.netty.util.CharsetUtil;

import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.*;

public class HttpMessageDecoderTest {

    @Test
    public void testHeaderWithNoValueAndMissingColon() {
        DecoderEmbedder<Object> embedder = new DecoderEmbedder<Object>(new HttpRequestDecoder());
        String requestStr = "GET /some/path HTTP/1.1\r\n" +
                "Content-Length: 0\r\n" +
                "Host:\r\n" +
                "netty.io\r\n\r\n";

        try {
            embedder.offer(ChannelBuffers.copiedBuffer(requestStr, CharsetUtil.US_ASCII));
            fail("Expected CodecEmbedderException");
        } catch (CodecEmbedderException e) {
            assertTrue(e.getCause() instanceof IllegalArgumentException);
            assertEquals("No colon found", e.getCause().getMessage());
        }
    }

    @Test
    public void testRequestHeaderWithWhitespaceAndMissingColon() {
        // Without the fix this was decoded as "Transfer-Encoding: " (empty value)
        // and the following Content-Length framed the body.
        assertNoColonFound(new HttpRequestDecoder(),
                "POST /some/path HTTP/1.1\r\n" +
                "Host: netty.io\r\n" +
                "Transfer-Encoding chunked\r\n" +
                "Content-Length: 0\r\n\r\n");
    }

    @Test
    public void testRequestHeaderNameWithTrailingWhitespaceAndMissingColon() {
        assertNoColonFound(new HttpRequestDecoder(),
                "GET /some/path HTTP/1.1\r\n" +
                "Host \r\n" +
                "Content-Length: 0\r\n\r\n");
    }

    @Test
    public void testFirstRequestHeaderWithLeadingWhitespaceAndMissingColon() {
        assertNoColonFound(new HttpRequestDecoder(),
                "GET /some/path HTTP/1.1\r\n" +
                " netty.io\r\n" +
                "Content-Length: 0\r\n\r\n");
    }

    @Test
    public void testResponseHeaderWithMissingColon() {
        assertNoColonFound(new HttpResponseDecoder(),
                "HTTP/1.1 200 OK\r\n" +
                "Content-Length: 0\r\n" +
                "Server:\r\n" +
                "netty.io\r\n\r\n");
    }

    @Test
    public void testResponseHeaderWithWhitespaceAndMissingColon() {
        assertNoColonFound(new HttpResponseDecoder(),
                "HTTP/1.1 200 OK\r\n" +
                "Transfer-Encoding chunked\r\n" +
                "Content-Length: 0\r\n\r\n");
    }

    @Test
    public void testTrailingHeaderWithMissingColon() {
        assertNoColonFound(new HttpRequestDecoder(),
                "POST /some/path HTTP/1.1\r\n" +
                "Transfer-Encoding: chunked\r\n\r\n" +
                "0\r\n" +
                "netty.io\r\n\r\n");
    }

    @Test
    public void testHeaderWithEmptyValueIsAccepted() {
        DecoderEmbedder<Object> embedder = new DecoderEmbedder<Object>(new HttpRequestDecoder());
        String requestStr = "GET /some/path HTTP/1.1\r\n" +
                "Host:\r\n" +
                "X-Empty: \r\n" +
                "Content-Length: 0\r\n\r\n";

        assertTrue(embedder.offer(ChannelBuffers.copiedBuffer(requestStr, CharsetUtil.US_ASCII)));
        HttpRequest request = (HttpRequest) embedder.poll();
        assertEquals("", request.getHeader(HttpHeaders.Names.HOST));
        assertEquals("", request.getHeader("X-Empty"));
        assertEquals(0, HttpHeaders.getContentLength(request));
        assertNull(embedder.poll());
        assertFalse(embedder.finish());
    }

    @Test
    public void testMultipleContentLengthHeaders() {
        String requestStr = "GET /some/path HTTP/1.1\r\n" +
                "Content-Length: 1\r\n" +
                "Content-Length: 0\r\n\r\n" +
                "b";
        testInvalidHeaders0(requestStr);
    }

    @Test
    public void testMultipleContentLengthHeaders2() {
        String requestStr = "GET /some/path HTTP/1.1\r\n" +
                "Content-Length: 1\r\n" +
                "Connection: close\r\n" +
                "Content-Length: 0\r\n\r\n" +
                "b";
        testInvalidHeaders0(requestStr);
    }

    @Test
    public void testContentLengthHeaderWithCommaValue() {
        String requestStr = "GET /some/path HTTP/1.1\r\n" +
                "Content-Length: 1,1\r\n\r\n" +
                "b";
        testInvalidHeaders0(requestStr);
    }

    @Test
    public void testMultipleContentLengthHeadersWithFolding() {
        String requestStr = "POST / HTTP/1.1\r\n" +
                "Host: example.com\r\n" +
                "Connection: close\r\n" +
                "Content-Length: 5\r\n" +
                "Content-Length:\r\n" +
                "\t6\r\n\r\n" +
                "123456";
        testInvalidHeaders0(requestStr);
    }

    @Test
    public void testMultipleContentLengthHeadersHttp10() {
        String requestStr = "POST /some/path HTTP/1.0\r\n" +
                "Content-Length: 1\r\n" +
                "Content-Length: 0\r\n\r\n" +
                "b";
        testInvalidHeaders0(requestStr);
    }

    @Test
    public void testMultipleContentLengthHeadersHttp09() {
        String requestStr = "POST /some/path HTTP/0.9\r\n" +
                "Content-Length: 1\r\n" +
                "Content-Length: 0\r\n\r\n" +
                "b";
        testInvalidHeaders0(requestStr);
    }

    @Test
    public void testMultipleContentLengthHeadersResponse() {
        String responseStr = "HTTP/1.1 200 OK\r\n" +
                "Content-Length: 1\r\n" +
                "Content-Length: 0\r\n\r\n" +
                "b";
        testInvalidHeaders0(new HttpResponseDecoder(), responseStr);
    }

    @Test
    public void testMultipleContentLengthHeadersAndChunked() {
        String requestStr = "POST / HTTP/1.1\r\n" +
                "Host: example.com\r\n" +
                "Content-Length: 5\r\n" +
                "Content-Length: 0\r\n" +
                "Transfer-Encoding: chunked\r\n\r\n" +
                "0\r\n\r\n";
        testInvalidHeaders0(requestStr);
    }

    @Test
    public void testContentLengthHeaderWithCommaValueAndChunked() {
        String requestStr = "POST / HTTP/1.1\r\n" +
                "Host: example.com\r\n" +
                "Content-Length: 5,5\r\n" +
                "Transfer-Encoding: chunked\r\n\r\n" +
                "0\r\n\r\n";
        testInvalidHeaders0(requestStr);
    }

    @Test
    public void testEmptyContentLength() {
        DecoderEmbedder<Object> embedder = new DecoderEmbedder<Object>(new HttpRequestDecoder());
        String requestStr = "POST / HTTP/1.1\r\n" +
                "Host: example.com\r\n" +
                "Content-Length:\r\n\r\n";
        try {
            embedder.offer(ChannelBuffers.copiedBuffer(requestStr, CharsetUtil.US_ASCII));
            fail("Expected CodecEmbedderException");
        } catch (CodecEmbedderException e) {
            assertTrue(e.getCause() instanceof IllegalArgumentException);
            assertEquals("Content-Length value is not a number: ", e.getCause().getMessage());
        }
    }

    @Test
    public void testEmptyContentLengthAndChunked() {
        String requestStr = "POST / HTTP/1.1\r\n" +
                "Host: example.com\r\n" +
                "Content-Length:\r\n" +
                "Transfer-Encoding: chunked\r\n\r\n" +
                "0\r\n\r\n";
        testInvalidHeaders0(requestStr);
    }

    @Test
    public void testContentLengthAndTransferEncodingChunked() {
        String requestStr = "POST / HTTP/1.1\r\n" +
                "Host: example.com\r\n" +
                "Connection: close\r\n" +
                "Content-Length: 5\r\n" +
                "Transfer-Encoding: chunked\r\n\r\n" +
                "0\r\n\r\n";
        assertContentLengthNotAllowed(new HttpRequestDecoder(), requestStr);
    }

    @Test
    public void testContentLengthAndTransferEncodingChunkedResponse() {
        String responseStr = "HTTP/1.1 200 OK\r\n" +
                "Content-Length: 5\r\n" +
                "Transfer-Encoding: chunked\r\n\r\n" +
                "0\r\n\r\n";
        assertContentLengthNotAllowed(new HttpResponseDecoder(), responseStr);
    }

    @Test
    public void testContentLengthAndTransferEncodingChunkedCanBeRejected() {
        HttpRequestDecoder decoder = new HttpRequestDecoder() {
            @Override
            protected void handleTransferEncodingChunkedWithContentLength(HttpMessage message) {
                throw new IllegalArgumentException("Both 'Content-Length' and 'Transfer-Encoding: chunked' found");
            }
        };
        String requestStr = "POST / HTTP/1.1\r\n" +
                "Host: example.com\r\n" +
                "Content-Length: 5\r\n" +
                "Transfer-Encoding: chunked\r\n\r\n" +
                "0\r\n\r\n";
        testInvalidHeaders0(decoder, requestStr);
    }

    @Test
    public void testContentLengthHeaderWithPositiveSign() {
        String requestStr = "GET /some/path HTTP/1.1\r\n" +
                "Content-Length: +1\r\n\r\n" +
                "b";
        testInvalidHeaders0(requestStr);
    }

    @Test
    public void testContentLengthHeaderWithPositiveSignSmuggledRequest() {
        // A front-end that does not understand "+5" would forward the body as the start of a new request.
        String requestStr = "POST / HTTP/1.1\r\n" +
                "Host: example.com\r\n" +
                "Content-Length: +5\r\n\r\n" +
                "helloGET /smuggled HTTP/1.1\r\n" +
                "Host: example.com\r\n\r\n";
        testInvalidHeaders0(requestStr);
    }

    @Test
    public void testContentLengthHeaderWithNegativeSign() {
        String requestStr = "GET /some/path HTTP/1.1\r\n" +
                "Content-Length: -1\r\n\r\n";
        testInvalidHeaders0(requestStr);
    }

    @Test
    public void testContentLengthHeaderWithNegativeValue() {
        String requestStr = "GET /some/path HTTP/1.1\r\n" +
                "Content-Length: -10\r\n\r\n";
        testInvalidHeaders0(requestStr);
    }

    @Test
    public void testContentLengthHeaderWithPositiveSignHttp10() {
        String requestStr = "GET /some/path HTTP/1.0\r\n" +
                "Content-Length: +1\r\n\r\n" +
                "b";
        testInvalidHeaders0(requestStr);
    }

    @Test
    public void testContentLengthHeaderWithPositiveSignAndChunked() {
        String requestStr = "POST / HTTP/1.1\r\n" +
                "Host: example.com\r\n" +
                "Content-Length: +5\r\n" +
                "Transfer-Encoding: chunked\r\n\r\n" +
                "0\r\n\r\n";
        testInvalidHeaders0(requestStr);
    }

    @Test
    public void testContentLengthHeaderNotANumber() {
        String requestStr = "GET /some/path HTTP/1.1\r\n" +
                "Content-Length: 1a\r\n\r\n" +
                "b";
        testInvalidHeaders0(requestStr);
    }

    @Test
    public void testContentLengthHeaderOverflow() {
        String requestStr = "GET /some/path HTTP/1.1\r\n" +
                "Content-Length: 99999999999999999999\r\n\r\n" +
                "b";
        testInvalidHeaders0(requestStr);
    }

    @Test
    public void testMultipleContentLengthHeadersSameValue() {
        // When allowDuplicateContentLengths is false (default), even identical values should be rejected
        String requestStr = "GET /some/path HTTP/1.1\r\n" +
                "Content-Length: 0\r\n" +
                "Content-Length: 0\r\n\r\n";
        testInvalidHeaders0(requestStr);
    }

    @Test
    public void testMultipleContentLengthHeadersSameValueWithComma() {
        // When allowDuplicateContentLengths is false (default), even identical
        // comma-separated values should be rejected
        String requestStr = "GET /some/path HTTP/1.1\r\n" +
                "Content-Length: 0, 0\r\n\r\n";
        testInvalidHeaders0(requestStr);
    }

    @Test
    public void testMultipleContentLengthHeadersSameValueHttp10() {
        String requestStr = "PUT /some/path HTTP/1.0\r\n" +
                "Content-Length: 1\r\n" +
                "Content-Length: 1\r\n\r\n" +
                "a";
        testInvalidHeaders0(requestStr);
    }

    @Test
    public void testAllowDuplicateContentLengthsSameValue() {
        String requestStr = "PUT /some/path HTTP/1.1\r\n" +
                "Content-Length: 1\r\n" +
                "Content-Length: 1\r\n\r\n" +
                "a";
        assertDuplicateContentLengthsNormalized(requestStr);
    }

    @Test
    public void testAllowDuplicateContentLengthsSameValueWithComma() {
        String requestStr = "PUT /some/path HTTP/1.1\r\n" +
                "Content-Length: 1, 1\r\n\r\n" +
                "a";
        assertDuplicateContentLengthsNormalized(requestStr);
    }

    @Test
    public void testAllowDuplicateContentLengthsSameValueHttp10() {
        String requestStr = "PUT /some/path HTTP/1.0\r\n" +
                "Content-Length: 1\r\n" +
                "Content-Length: 1\r\n\r\n" +
                "a";
        assertDuplicateContentLengthsNormalized(requestStr);
    }

    @Test
    public void testAllowDuplicateContentLengthsDifferentValues() {
        testInvalidHeaders0(newAllowDuplicateContentLengthsDecoder(), multipleContentLengthRequest("HTTP/1.1"));
    }

    @Test
    public void testAllowDuplicateContentLengthsDifferentValuesWithComma() {
        String requestStr = "PUT /some/path HTTP/1.1\r\n" +
                "Content-Length: 1, 2\r\n\r\n" +
                "ab";
        testInvalidHeaders0(newAllowDuplicateContentLengthsDecoder(), requestStr);
    }

    @Test
    public void testAllowDuplicateContentLengthsDifferentValuesHttp10() {
        testInvalidHeaders0(newAllowDuplicateContentLengthsDecoder(), multipleContentLengthRequest("HTTP/1.0"));
    }

    @Test
    public void testAllowDuplicateContentLengthsDifferentValuesHttp09() {
        testInvalidHeaders0(newAllowDuplicateContentLengthsDecoder(), multipleContentLengthRequest("HTTP/0.9"));
    }

    @Test
    public void testAllowDuplicateContentLengthsWithSign() {
        String requestStr = "PUT /some/path HTTP/1.1\r\n" +
                "Content-Length: +1\r\n" +
                "Content-Length: +1\r\n\r\n" +
                "a";
        testInvalidHeaders0(newAllowDuplicateContentLengthsDecoder(), requestStr);
    }

    @Test
    public void testAllowDuplicateContentLengthsEmptyValue() {
        String requestStr = "PUT /some/path HTTP/1.1\r\n" +
                "Content-Length: ,\r\n\r\n" +
                "a";
        testInvalidHeaders0(newAllowDuplicateContentLengthsDecoder(), requestStr);
    }

    @Test
    public void testAllowDuplicateContentLengthsAndChunked() {
        String requestStr = "POST / HTTP/1.1\r\n" +
                "Host: example.com\r\n" +
                "Content-Length: 5, 5\r\n" +
                "Transfer-Encoding: chunked\r\n\r\n" +
                "0\r\n\r\n";
        assertContentLengthNotAllowed(newAllowDuplicateContentLengthsDecoder(), requestStr);
    }

    @Test
    public void testContentLengthHeaderWithPositiveSignResponse() {
        String responseStr = "HTTP/1.1 200 OK\r\n" +
                "Content-Length: +1\r\n\r\n" +
                "a";
        testInvalidHeaders0(new HttpResponseDecoder(), responseStr);
    }

    @Test
    public void testAllowDuplicateContentLengthsResponse() {
        String responseStr = "HTTP/1.1 200 OK\r\n" +
                "Content-Length: 1\r\n" +
                "Content-Length: 1\r\n\r\n" +
                "a";
        DecoderEmbedder<Object> embedder =
                new DecoderEmbedder<Object>(new HttpResponseDecoder(4096, 8192, 8192, true));
        assertTrue(embedder.offer(ChannelBuffers.copiedBuffer(responseStr, CharsetUtil.US_ASCII)));
        Object msg = embedder.poll();
        assertTrue(msg instanceof HttpResponse);
        HttpResponse response = (HttpResponse) msg;
        assertEquals(1, response.getHeaders(HttpHeaders.Names.CONTENT_LENGTH).size());
        assertEquals("1", response.getHeader(HttpHeaders.Names.CONTENT_LENGTH));
        assertEquals("a", response.getContent().toString(CharsetUtil.US_ASCII));
        assertNull(embedder.poll());
        assertFalse(embedder.finish());
    }

    @Test
    public void testValidContentLength() {
        String requestStr = "PUT /some/path HTTP/1.1\r\n" +
                "Content-Length: 2\r\n\r\n" +
                "ab";
        DecoderEmbedder<Object> embedder = new DecoderEmbedder<Object>(new HttpRequestDecoder());
        assertTrue(embedder.offer(ChannelBuffers.copiedBuffer(requestStr, CharsetUtil.US_ASCII)));
        Object msg = embedder.poll();
        assertTrue(msg instanceof HttpRequest);
        HttpRequest request = (HttpRequest) msg;
        assertEquals("2", request.getHeader(HttpHeaders.Names.CONTENT_LENGTH));
        assertEquals("ab", request.getContent().toString(CharsetUtil.US_ASCII));
        assertNull(embedder.poll());
        assertFalse(embedder.finish());
    }

    private static HttpMessageDecoder newAllowDuplicateContentLengthsDecoder() {
        return new HttpRequestDecoder(4096, 8192, 8192, true);
    }

    private static void assertDuplicateContentLengthsNormalized(String requestStr) {
        DecoderEmbedder<Object> embedder = new DecoderEmbedder<Object>(newAllowDuplicateContentLengthsDecoder());
        assertTrue(embedder.offer(ChannelBuffers.copiedBuffer(requestStr, CharsetUtil.US_ASCII)));
        Object msg = embedder.poll();
        assertTrue(msg instanceof HttpRequest);
        HttpRequest request = (HttpRequest) msg;
        // The duplicated field-values must be replaced with a single valid Content-Length field
        assertEquals(1, request.getHeaders(HttpHeaders.Names.CONTENT_LENGTH).size());
        assertEquals("1", request.getHeader(HttpHeaders.Names.CONTENT_LENGTH));
        assertEquals("a", request.getContent().toString(CharsetUtil.US_ASCII));
        assertNull(embedder.poll());
        assertFalse(embedder.finish());
    }

    private static String multipleContentLengthRequest(String version) {
        return "PUT /some/path " + version + "\r\n" +
                "Content-Length: 1\r\n" +
                "Content-Length: 2\r\n\r\n" +
                "ab";
    }

    // ---------------------------------------------------------------------
    // GHSA-wx5j-54mm-rqqq: header names must be bracketed by OWS only.
    // The decoder used to silently strip every Character.isWhitespace char,
    // which let an attacker smuggle control characters around a header name.
    // The strict OWS check now rejects 0x0c (FF) and 0x1c-0x1f (FS/GS/RS/US)
    // both before the name and between the name and the colon.
    // ---------------------------------------------------------------------

    @Test
    public void testRequestHeaderNameStartsWithControlChar1c() {
        testRequestHeaderNameStartsWithControlChar(0x1c);
    }

    @Test
    public void testRequestHeaderNameStartsWithControlChar1d() {
        testRequestHeaderNameStartsWithControlChar(0x1d);
    }

    @Test
    public void testRequestHeaderNameStartsWithControlChar1e() {
        testRequestHeaderNameStartsWithControlChar(0x1e);
    }

    @Test
    public void testRequestHeaderNameStartsWithControlChar1f() {
        testRequestHeaderNameStartsWithControlChar(0x1f);
    }

    @Test
    public void testRequestHeaderNameStartsWithControlChar0c() {
        testRequestHeaderNameStartsWithControlChar(0x0c);
    }

    private static void testRequestHeaderNameStartsWithControlChar(int controlChar) {
        ChannelBuffer requestBuffer = ChannelBuffers.dynamicBuffer();
        requestBuffer.writeBytes(ChannelBuffers.copiedBuffer("GET /some/path HTTP/1.1\r\nHost: netty.io\r\n", CharsetUtil.US_ASCII));
        requestBuffer.writeByte(controlChar);
        requestBuffer.writeBytes(ChannelBuffers.copiedBuffer("Transfer-Encoding: chunked\r\n\r\n", CharsetUtil.US_ASCII));
        testInvalidRequestHeaders0(requestBuffer);
    }

    @Test
    public void testRequestHeaderNameEndsWithControlChar1c() {
        testRequestHeaderNameEndsWithControlChar(0x1c);
    }

    @Test
    public void testRequestHeaderNameEndsWithControlChar1d() {
        testRequestHeaderNameEndsWithControlChar(0x1d);
    }

    @Test
    public void testRequestHeaderNameEndsWithControlChar1e() {
        testRequestHeaderNameEndsWithControlChar(0x1e);
    }

    @Test
    public void testRequestHeaderNameEndsWithControlChar1f() {
        testRequestHeaderNameEndsWithControlChar(0x1f);
    }

    @Test
    public void testRequestHeaderNameEndsWithControlChar0c() {
        testRequestHeaderNameEndsWithControlChar(0x0c);
    }

    private static void testRequestHeaderNameEndsWithControlChar(int controlChar) {
        ChannelBuffer requestBuffer = ChannelBuffers.dynamicBuffer();
        requestBuffer.writeBytes(ChannelBuffers.copiedBuffer("GET /some/path HTTP/1.1\r\nHost: netty.io\r\n", CharsetUtil.US_ASCII));
        requestBuffer.writeBytes(ChannelBuffers.copiedBuffer("Transfer-Encoding", CharsetUtil.US_ASCII));
        requestBuffer.writeByte(controlChar);
        requestBuffer.writeBytes(ChannelBuffers.copiedBuffer(": chunked\r\n\r\n", CharsetUtil.US_ASCII));
        testInvalidRequestHeaders0(requestBuffer);
    }

    @Test
    public void testResponseHeaderNameStartsWithControlChar1c() {
        testResponseHeaderNameStartsWithControlChar(0x1c);
    }

    @Test
    public void testResponseHeaderNameStartsWithControlChar1d() {
        testResponseHeaderNameStartsWithControlChar(0x1d);
    }

    @Test
    public void testResponseHeaderNameStartsWithControlChar1e() {
        testResponseHeaderNameStartsWithControlChar(0x1e);
    }

    @Test
    public void testResponseHeaderNameStartsWithControlChar1f() {
        testResponseHeaderNameStartsWithControlChar(0x1f);
    }

    @Test
    public void testResponseHeaderNameStartsWithControlChar0c() {
        testResponseHeaderNameStartsWithControlChar(0x0c);
    }

    private static void testResponseHeaderNameStartsWithControlChar(int controlChar) {
        ChannelBuffer responseBuffer = ChannelBuffers.dynamicBuffer();
        responseBuffer.writeBytes(ChannelBuffers.copiedBuffer("HTTP/1.1 200 OK\r\nHost: netty.io\r\n", CharsetUtil.US_ASCII));
        responseBuffer.writeByte(controlChar);
        responseBuffer.writeBytes(ChannelBuffers.copiedBuffer("Transfer-Encoding: chunked\r\n\r\n", CharsetUtil.US_ASCII));
        testInvalidResponseHeaders0(responseBuffer);
    }

    @Test
    public void testResponseHeaderNameEndsWithControlChar1c() {
        testResponseHeaderNameEndsWithControlChar(0x1c);
    }

    @Test
    public void testResponseHeaderNameEndsWithControlChar1d() {
        testResponseHeaderNameEndsWithControlChar(0x1d);
    }

    @Test
    public void testResponseHeaderNameEndsWithControlChar1e() {
        testResponseHeaderNameEndsWithControlChar(0x1e);
    }

    @Test
    public void testResponseHeaderNameEndsWithControlChar1f() {
        testResponseHeaderNameEndsWithControlChar(0x1f);
    }

    @Test
    public void testResponseHeaderNameEndsWithControlChar0c() {
        testResponseHeaderNameEndsWithControlChar(0x0c);
    }

    private static void testResponseHeaderNameEndsWithControlChar(int controlChar) {
        ChannelBuffer responseBuffer = ChannelBuffers.dynamicBuffer();
        responseBuffer.writeBytes(ChannelBuffers.copiedBuffer("HTTP/1.1 200 OK\r\nHost: netty.io\r\n", CharsetUtil.US_ASCII));
        responseBuffer.writeBytes(ChannelBuffers.copiedBuffer("Transfer-Encoding", CharsetUtil.US_ASCII));
        responseBuffer.writeByte(controlChar);
        responseBuffer.writeBytes(ChannelBuffers.copiedBuffer(": chunked\r\n\r\n", CharsetUtil.US_ASCII));
        testInvalidResponseHeaders0(responseBuffer);
    }

    // ---------------------------------------------------------------------
    // CVE-2019-16869: no whitespace is allowed between a header field-name and
    // the colon (RFC 7230 section 3.2.4). For requests this must be rejected
    // (400 Bad Request); for responses the whitespace is silently skipped so
    // that interop with non-compliant servers is preserved.
    // Backport of netty/netty@39cafcb (issue #9571 / PR #9585).
    // ---------------------------------------------------------------------

    @Test
    public void testWhitespaceInRequestHeaderName() {
        // Without the fix this was decoded as "Transfer-Encoding: chunked", while a
        // front-end ignoring the malformed header would frame the message differently.
        String requestStr = "GET /some/path HTTP/1.1\r\n" +
                "Transfer-Encoding : chunked\r\n" +
                "Host: netty.io\r\n\r\n";
        testInvalidHeaders0(requestStr);
    }

    @Test
    public void testTabInRequestHeaderName() {
        String requestStr = "POST /some/path HTTP/1.1\r\n" +
                "Host: netty.io\r\n" +
                "Transfer-Encoding\t: chunked\r\n" +
                "Content-Length: 5\r\n\r\n" +
                "0\r\n\r\n";
        testInvalidHeaders0(requestStr);
    }

    @Test
    public void testWhitespaceInRequestTrailingHeaderName() {
        String requestStr = "POST /some/path HTTP/1.1\r\n" +
                "Transfer-Encoding: chunked\r\n\r\n" +
                "0\r\n" +
                "X-Trailer : netty\r\n\r\n";
        testInvalidHeaders0(requestStr);
    }

    @Test
    public void testWhitespaceInResponseHeaderName() {
        String responseStr = "HTTP/1.1 200 OK\r\n" +
                "Transfer-Encoding : chunked\r\n" +
                "Host: netty.io\r\n\r\n";
        DecoderEmbedder<Object> embedder = new DecoderEmbedder<Object>(new HttpResponseDecoder());
        assertTrue(embedder.offer(ChannelBuffers.copiedBuffer(responseStr, CharsetUtil.US_ASCII)));
        HttpResponse response = (HttpResponse) embedder.poll();
        assertNotNull(response);
        assertTrue(response.isChunked());
        assertEquals(HttpHeaders.Values.CHUNKED, response.getHeader(HttpHeaders.Names.TRANSFER_ENCODING));
        assertEquals("netty.io", response.getHeader(HttpHeaders.Names.HOST));
    }

    @Test
    public void testTabInResponseHeaderName() {
        String responseStr = "HTTP/1.1 200 OK\r\n" +
                "Content-Length\t: 1\r\n\r\n" +
                "a";
        DecoderEmbedder<Object> embedder = new DecoderEmbedder<Object>(new HttpResponseDecoder());
        assertTrue(embedder.offer(ChannelBuffers.copiedBuffer(responseStr, CharsetUtil.US_ASCII)));
        HttpResponse response = (HttpResponse) embedder.poll();
        assertNotNull(response);
        assertEquals("1", response.getHeader(HttpHeaders.Names.CONTENT_LENGTH));
        assertEquals("a", response.getContent().toString(CharsetUtil.US_ASCII));
        assertNull(embedder.poll());
    }

    // ---------------------------------------------------------------------
    // CVE-2025-58056 (GHSA-fghv-69vj-qj49): HTTP/1.1 lines must be terminated
    // by a CR LF octet pair (RFC 9112). A lone LF used to end a chunk-size line,
    // so a front-end that treats it as part of a chunk extension frames the
    // chunked body differently and a second request can be smuggled. Chunk-size
    // lines and chunk data delimiters are always parsed strictly; start- and
    // header field-lines are strict unless the
    // io.netty.handler.codec.http.defaultStrictLineParsing property is false.
    // Backport of netty/netty@39d3ecf. See https://w4ke.info/2025/06/18/funky-chunks.html
    // ---------------------------------------------------------------------

    private static final String STRICT_LINE_PARSING_PROPERTY =
            "io.netty.handler.codec.http.defaultStrictLineParsing";
    private static final String INVALID_LINE_SEPARATOR =
            "HTTP start- and header field-lines must be terminated by a CR LF octet pair";
    private static final String INVALID_CHUNK_LINE_SEPARATOR =
            "HTTP chunk header lines must be terminated by a CR LF octet pair";
    private static final String INVALID_CHUNK_TERMINATION =
            "Chunk data sections must be terminated by a CR LF octet pair";

    private static final String CHUNKED_REQUEST_HEAD = "GET /one HTTP/1.1\r\n" +
            "Host: localhost\r\n" +
            "Transfer-Encoding: chunked\r\n\r\n";
    private static final String CHUNKED_RESPONSE_HEAD = "HTTP/1.1 200 OK\r\n" +
            "Transfer-Encoding: chunked\r\n\r\n";

    private static final String BODY = "12345678";
    private static final String CONTENT_CRLF_DELIMITERS = createContent("\r\n", "\r\n");
    private static final String CONTENT_LF_DELIMITERS = createContent("\n", "\n");
    private static final String CONTENT_MIXED_DELIMITERS = createContent("\r\n", "\n");

    private static String createContent(String lineDelimiter, String lineDelimiter2) {
        return "GET /some/path?foo=bar&wibble=eek HTTP/1.1\r\n" +
                "Host: localhost" + lineDelimiter2 +
                "Connection: keep-alive" + lineDelimiter +
                "Accept: text/html" + lineDelimiter2 +
                "X-Foo: bar" + lineDelimiter +
                "Content-Length: " + BODY.length() + lineDelimiter2 +
                "\r\n" +
                BODY;
    }

    @Test
    public void mustRejectImproperlyTerminatedChunkExtensionsRequest() {
        assertChunkedMessageRejected(new HttpRequestDecoder(), CHUNKED_REQUEST_HEAD +
                "2;\n" + // Chunk size followed by illegal single newline (not preceded by carriage return)
                "xx\r\n" +
                "45\r\n" +
                "0\r\n\r\n" +
                "GET /two HTTP/1.1\r\n" +
                "Host: localhost\r\n" +
                "Transfer-Encoding: chunked\r\n\r\n" +
                "0\r\n\r\n", INVALID_CHUNK_LINE_SEPARATOR);
    }

    @Test
    public void mustRejectImproperlyTerminatedChunkExtensionsResponse() {
        assertChunkedMessageRejected(new HttpResponseDecoder(), CHUNKED_RESPONSE_HEAD +
                "2;\n" + // Chunk size followed by illegal single newline (not preceded by carriage return)
                "xx\r\n" +
                "1D\r\n" +
                "0\r\n\r\n" +
                "HTTP/1.1 200 OK\r\n" +
                "Transfer-Encoding: chunked\r\n\r\n" +
                "0\r\n\r\n", INVALID_CHUNK_LINE_SEPARATOR);
    }

    @Test
    public void mustRejectImproperlyTerminatedChunkExtensionsWithoutStrictLineParsing() {
        // Chunk-size lines are parsed strictly regardless of the strict line parsing setting.
        assertChunkedMessageRejected(newNonStrictDecoder(true), CHUNKED_REQUEST_HEAD +
                "2;\n" +
                "xx\r\n" +
                "45\r\n" +
                "0\r\n\r\n" +
                "GET /two HTTP/1.1\r\n" +
                "Host: localhost\r\n" +
                "Transfer-Encoding: chunked\r\n\r\n" +
                "0\r\n\r\n", INVALID_CHUNK_LINE_SEPARATOR);
    }

    @Test
    public void mustRejectChunkSizeTerminatedByLoneLineFeed() {
        assertChunkedMessageRejected(new HttpRequestDecoder(), CHUNKED_REQUEST_HEAD +
                "2\n" +
                "xx\r\n" +
                "0\r\n\r\n", INVALID_CHUNK_LINE_SEPARATOR);
    }

    @Test
    public void mustRejectChunkSizeWithBareCarriageReturn() {
        // The CR and the octet following it used to be dropped silently, so this was read as a chunk
        // size of 1, while a recipient that strips the bare CR reads a chunk size of 0x10.
        assertChunkedMessageRejected(new HttpRequestDecoder(), CHUNKED_REQUEST_HEAD +
                "1\r0\r\n" +
                "a\r\n" +
                "0\r\n\r\n", INVALID_CHUNK_LINE_SEPARATOR);
    }

    @Test
    public void mustRejectImproperlyTerminatedChunkBodiesRequest() {
        assertChunkedMessageRejected(new HttpRequestDecoder(), CHUNKED_REQUEST_HEAD +
                "5\r\n" +
                "AAAAAXX" + // Chunk body contains extra (XX) bytes, and no CRLF terminator.
                "45\r\n" +
                "0\r\n" +
                "GET /two HTTP/1.1\r\n" +
                "Host: localhost\r\n" +
                "Transfer-Encoding: chunked\r\n\r\n" +
                "0\r\n\r\n", INVALID_CHUNK_TERMINATION, "AAAAA");
    }

    @Test
    public void mustRejectImproperlyTerminatedChunkBodiesResponse() {
        assertChunkedMessageRejected(new HttpResponseDecoder(), CHUNKED_RESPONSE_HEAD +
                "5\r\n" +
                "AAAAXX" + // Chunk body contains extra (XX) bytes, and no CRLF terminator.
                "1D\r\n" +
                "0\r\n" +
                "HTTP/1.1 200 OK\r\n" +
                "Transfer-Encoding: chunked\r\n\r\n" +
                "0\r\n\r\n", INVALID_CHUNK_TERMINATION, "AAAAX");
    }

    @Test
    public void mustRejectChunkBodiesFollowedByExtraBytes() {
        // The extra bytes before the CR LF used to be skipped silently.
        assertChunkedMessageRejected(new HttpRequestDecoder(), CHUNKED_REQUEST_HEAD +
                "5\r\n" +
                "AAAAAXX\r\n" +
                "0\r\n\r\n", INVALID_CHUNK_TERMINATION, "AAAAA");
    }

    @Test
    public void mustRejectChunkBodiesTerminatedByLoneLineFeed() {
        assertChunkedMessageRejected(new HttpRequestDecoder(), CHUNKED_REQUEST_HEAD +
                "5\r\n" +
                "AAAAA\n" +
                "0\r\n\r\n", INVALID_CHUNK_TERMINATION, "AAAAA");
    }

    @Test
    public void mustRejectImproperlyTerminatedChunkBodiesWithoutStrictLineParsing() {
        assertChunkedMessageRejected(newNonStrictDecoder(true), CHUNKED_REQUEST_HEAD +
                "5\r\n" +
                "AAAAA\n" +
                "0\r\n\r\n", INVALID_CHUNK_TERMINATION, "AAAAA");
    }

    @Test
    public void testChunkDelimiterSplitAcrossBuffers() {
        DecoderEmbedder<Object> embedder = new DecoderEmbedder<Object>(new HttpRequestDecoder());
        embedder.offer(ChannelBuffers.copiedBuffer(CHUNKED_REQUEST_HEAD +
                "1\r\n" +
                "a", CharsetUtil.US_ASCII));
        HttpRequest request = (HttpRequest) embedder.poll();
        assertTrue(request.isChunked());
        HttpChunk chunk = (HttpChunk) embedder.poll();
        assertEquals("a", chunk.getContent().toString(CharsetUtil.US_ASCII));
        for (String part : new String[] { "\r", "\n", "0\r", "\n\r" }) {
            embedder.offer(ChannelBuffers.copiedBuffer(part, CharsetUtil.US_ASCII));
            assertNull(embedder.poll());
        }
        embedder.offer(ChannelBuffers.copiedBuffer("\n", CharsetUtil.US_ASCII));
        assertTrue(embedder.poll() instanceof HttpChunkTrailer);
        assertNull(embedder.poll());
        assertFalse(embedder.finish());
    }

    @Test
    public void mustRejectLoneLineFeedInInitialLineRequest() {
        assertLineSeparatorRejected(new HttpRequestDecoder(), "GET /some/path HTTP/1.1\n" +
                "Host: localhost\r\n\r\n");
    }

    @Test
    public void mustRejectLoneLineFeedInInitialLineResponse() {
        assertLineSeparatorRejected(new HttpResponseDecoder(), "HTTP/1.1 200 OK\n" +
                "Content-Length: 0\r\n\r\n");
    }

    @Test
    public void mustRejectBareCarriageReturnInInitialLineRequest() {
        // The CR and the octet following it used to be dropped silently.
        assertLineSeparatorRejected(new HttpRequestDecoder(), "GET /some/path\rX HTTP/1.1\r\n" +
                "Host: localhost\r\n\r\n");
    }

    @Test
    public void mustRejectLoneLineFeedInHeadersRequest() {
        // A recipient that only splits on CR LF sees a single "X-Foo" header and no chunked framing.
        assertLineSeparatorRejected(new HttpRequestDecoder(), "POST / HTTP/1.1\r\n" +
                "Host: localhost\r\n" +
                "X-Foo: bar\n" +
                "Transfer-Encoding: chunked\r\n\r\n" +
                "0\r\n\r\n" +
                "GET /smuggled HTTP/1.1\r\n" +
                "Host: localhost\r\n\r\n");
    }

    @Test
    public void mustRejectBareCarriageReturnInHeadersRequest() {
        // The CR used to be dropped silently, turning "chunk\red" into "chunked".
        assertLineSeparatorRejected(new HttpRequestDecoder(), "POST / HTTP/1.1\r\n" +
                "Host: localhost\r\n" +
                "Transfer-Encoding: chunk\red\r\n\r\n" +
                "0\r\n\r\n");
    }

    @Test
    public void mustRejectLoneLineFeedInHeadersResponse() {
        assertLineSeparatorRejected(new HttpResponseDecoder(), "HTTP/1.1 200 OK\r\n" +
                "X-Foo: bar\n" +
                "Content-Length: 0\r\n\r\n");
    }

    @Test
    public void mustRejectLoneLineFeedInTrailersRequest() {
        assertChunkedMessageRejected(new HttpRequestDecoder(), CHUNKED_REQUEST_HEAD +
                "1\r\n" +
                "a\r\n" +
                "0\r\n" +
                "X-Trailer: foo\n" +
                "\r\n", INVALID_LINE_SEPARATOR, "a");
    }

    @Test
    public void testLoneLineFeedAcceptedWithoutStrictLineParsing() {
        DecoderEmbedder<Object> embedder = new DecoderEmbedder<Object>(newNonStrictDecoder(true));
        embedder.offer(ChannelBuffers.copiedBuffer("GET /some/path HTTP/1.1\n" +
                "Host: localhost\n" +
                "Transfer-Encoding: chunked\n\n" +
                "1\r\n" +
                "a\r\n" +
                "0\r\n" +
                "X-Trailer: foo\n" +
                "\n", CharsetUtil.US_ASCII));
        HttpRequest request = (HttpRequest) embedder.poll();
        assertEquals("/some/path", request.getUri());
        assertEquals("localhost", request.getHeader(HttpHeaders.Names.HOST));
        assertTrue(request.isChunked());
        HttpChunk chunk = (HttpChunk) embedder.poll();
        assertEquals("a", chunk.getContent().toString(CharsetUtil.US_ASCII));
        HttpChunkTrailer trailer = (HttpChunkTrailer) embedder.poll();
        assertEquals("foo", trailer.getHeader("X-Trailer"));
        assertNull(embedder.poll());
        assertFalse(embedder.finish());
    }

    @Test
    public void testLoneLineFeedAcceptedWithoutStrictLineParsingResponse() {
        DecoderEmbedder<Object> embedder = new DecoderEmbedder<Object>(newNonStrictDecoder(false));
        embedder.offer(ChannelBuffers.copiedBuffer("HTTP/1.1 200 OK\n" +
                "X-Foo: bar\n" +
                "Content-Length: 1\n\n" +
                "a", CharsetUtil.US_ASCII));
        HttpResponse response = (HttpResponse) embedder.poll();
        assertEquals(HttpResponseStatus.OK, response.getStatus());
        assertEquals("bar", response.getHeader("X-Foo"));
        assertEquals("a", response.getContent().toString(CharsetUtil.US_ASCII));
        assertNull(embedder.poll());
        assertFalse(embedder.finish());
    }

    @Test
    public void testDecodeWholeRequestAtOnceCRLFDelimiters() {
        testDecodeWholeRequestAtOnce(CONTENT_CRLF_DELIMITERS, true, false);
    }

    @Test
    public void testDecodeWholeRequestAtOnceFailsWithLFDelimiters() {
        testDecodeWholeRequestAtOnce(CONTENT_LF_DELIMITERS, true, true);
    }

    @Test
    public void testDecodeWholeRequestAtOnceFailsWithMixedDelimiters() {
        testDecodeWholeRequestAtOnce(CONTENT_MIXED_DELIMITERS, true, true);
    }

    @Test
    public void testDecodeWholeRequestAtOnceLFDelimitersWithoutStrictLineParsing() {
        testDecodeWholeRequestAtOnce(CONTENT_LF_DELIMITERS, false, false);
    }

    @Test
    public void testDecodeWholeRequestAtOnceMixedDelimitersWithoutStrictLineParsing() {
        testDecodeWholeRequestAtOnce(CONTENT_MIXED_DELIMITERS, false, false);
    }

    @Test
    public void testDecodeWholeRequestInMultipleStepsCRLFDelimiters() {
        testDecodeWholeRequestInMultipleSteps(CONTENT_CRLF_DELIMITERS, true, false);
    }

    @Test
    public void testDecodeWholeRequestInMultipleStepsFailsWithLFDelimiters() {
        testDecodeWholeRequestInMultipleSteps(CONTENT_LF_DELIMITERS, true, true);
    }

    @Test
    public void testDecodeWholeRequestInMultipleStepsFailsWithMixedDelimiters() {
        testDecodeWholeRequestInMultipleSteps(CONTENT_MIXED_DELIMITERS, true, true);
    }

    @Test
    public void testDecodeWholeRequestInMultipleStepsLFDelimitersWithoutStrictLineParsing() {
        testDecodeWholeRequestInMultipleSteps(CONTENT_LF_DELIMITERS, false, false);
    }

    @Test
    public void testDecodeWholeRequestInMultipleStepsMixedDelimitersWithoutStrictLineParsing() {
        testDecodeWholeRequestInMultipleSteps(CONTENT_MIXED_DELIMITERS, false, false);
    }

    private static void testDecodeWholeRequestAtOnce(
            String content, boolean strictLineParsing, boolean expectFailure) {
        DecoderEmbedder<Object> embedder = new DecoderEmbedder<Object>(
                strictLineParsing ? new HttpRequestDecoder() : newNonStrictDecoder(true));
        boolean failed = false;
        try {
            embedder.offer(ChannelBuffers.copiedBuffer(content, CharsetUtil.US_ASCII));
        } catch (CodecEmbedderException e) {
            assertLineSeparatorError(e, INVALID_LINE_SEPARATOR);
            failed = true;
        }
        assertDecodedRequest(embedder, expectFailure, failed);
    }

    private static void testDecodeWholeRequestInMultipleSteps(
            String content, boolean strictLineParsing, boolean expectFailure) {
        for (int i = 1; i < content.length(); i ++) {
            testDecodeWholeRequestInMultipleSteps(content, i, strictLineParsing, expectFailure);
        }
    }

    private static void testDecodeWholeRequestInMultipleSteps(
            String content, int fragmentSize, boolean strictLineParsing, boolean expectFailure) {
        DecoderEmbedder<Object> embedder = new DecoderEmbedder<Object>(
                strictLineParsing ? new HttpRequestDecoder() : newNonStrictDecoder(true));
        boolean failed = false;
        for (int a = 0; a < content.length() && !failed; a += fragmentSize) {
            int b = Math.min(a + fragmentSize, content.length());
            try {
                embedder.offer(ChannelBuffers.copiedBuffer(content.substring(a, b), CharsetUtil.US_ASCII));
            } catch (CodecEmbedderException e) {
                assertLineSeparatorError(e, INVALID_LINE_SEPARATOR);
                failed = true;
            }
        }
        assertDecodedRequest(embedder, expectFailure, failed);
    }

    private static void assertDecodedRequest(DecoderEmbedder<Object> embedder, boolean expectFailure, boolean failed) {
        assertEquals("decoding failed", expectFailure, failed);
        if (expectFailure) {
            // No message must be produced from a request with an invalid line separator.
            assertNull(embedder.poll());
            return;
        }
        HttpRequest request = (HttpRequest) embedder.poll();
        assertNotNull(request);
        assertEquals("/some/path?foo=bar&wibble=eek", request.getUri());
        assertEquals("localhost", request.getHeader(HttpHeaders.Names.HOST));
        assertEquals("keep-alive", request.getHeader(HttpHeaders.Names.CONNECTION));
        assertEquals("text/html", request.getHeader(HttpHeaders.Names.ACCEPT));
        assertEquals("bar", request.getHeader("X-Foo"));
        assertEquals(BODY, request.getContent().toString(CharsetUtil.US_ASCII));
        assertNull(embedder.poll());
        assertFalse(embedder.finish());
    }

    private static HttpMessageDecoder newNonStrictDecoder(boolean decodingRequest) {
        String old = System.setProperty(STRICT_LINE_PARSING_PROPERTY, "false");
        try {
            if (decodingRequest) {
                return new HttpRequestDecoder();
            }
            return new HttpResponseDecoder();
        } finally {
            if (old == null) {
                System.clearProperty(STRICT_LINE_PARSING_PROPERTY);
            } else {
                System.setProperty(STRICT_LINE_PARSING_PROPERTY, old);
            }
        }
    }

    private static void assertLineSeparatorError(CodecEmbedderException e, String expectedMessage) {
        assertEquals(IllegalArgumentException.class, e.getCause().getClass());
        assertEquals(expectedMessage, e.getCause().getMessage());
    }

    private static void assertLineSeparatorRejected(HttpMessageDecoder decoder, String messageStr) {
        DecoderEmbedder<Object> embedder = new DecoderEmbedder<Object>(decoder);
        try {
            embedder.offer(ChannelBuffers.copiedBuffer(messageStr, CharsetUtil.US_ASCII));
            fail("Expected CodecEmbedderException");
        } catch (CodecEmbedderException e) {
            assertLineSeparatorError(e, INVALID_LINE_SEPARATOR);
        }
        assertNull(embedder.poll());
    }

    private static void assertChunkedMessageRejected(
            HttpMessageDecoder decoder, String messageStr, String expectedError, String... expectedChunks) {
        DecoderEmbedder<Object> embedder = new DecoderEmbedder<Object>(decoder);
        try {
            embedder.offer(ChannelBuffers.copiedBuffer(messageStr, CharsetUtil.US_ASCII));
            fail("Expected CodecEmbedderException");
        } catch (CodecEmbedderException e) {
            assertLineSeparatorError(e, expectedError);
        }
        // The headers are parsed just fine...
        HttpMessage message = (HttpMessage) embedder.poll();
        assertTrue(message.isChunked());
        assertEquals(HttpHeaders.Values.CHUNKED, message.getHeader(HttpHeaders.Names.TRANSFER_ENCODING));
        // ...as is the content promised by the chunk length...
        for (String expectedChunk : expectedChunks) {
            HttpChunk chunk = (HttpChunk) embedder.poll();
            assertEquals(expectedChunk, chunk.getContent().toString(CharsetUtil.US_ASCII));
        }
        // ...but nothing after the improperly terminated line, so no further message can be smuggled.
        assertNull(embedder.poll());
    }

    // ---------------------------------------------------------------------
    // CVE-2026-33870 (GHSA-pwqr-wmgm-9rr8): chunk extensions must follow the
    // grammar of RFC 9112 section 7.1, so that line breaks (or other control
    // characters) hidden in a chunk extension, e.g. inside a quoted-string,
    // cannot be used to smuggle a request past a front-end proxy.
    // See https://w4ke.info/2025/10/29/funky-chunks-2.html
    // Backport of netty/netty@60e53c9 and netty/netty@0841072.
    // ---------------------------------------------------------------------

    private static final String INVALID_CHUNK_EXTENSION = "Invalid chunk extension";

    @Test
    public void mustParseChunkExtensionsWithQuotedStringsRequest() {
        assertChunkLineAccepted(new HttpRequestDecoder(), CHUNKED_REQUEST_HEAD +
                "1;a=\" ;\t\"\r\n" + // chunk extension quote end
                "Y\r\n" +
                "0\r\n" +
                "\r\n");
    }

    @Test
    public void mustParseChunkExtensionsWithQuotedStringsResponse() {
        assertChunkLineAccepted(new HttpResponseDecoder(), CHUNKED_RESPONSE_HEAD +
                "1;a=\" ;\t\"\r\n" +
                "Y\r\n" +
                "0\r\n" +
                "\r\n");
    }

    @Test
    public void mustRejectChunkExtensionsWithLineBreaksInQuotedStringsRequest() {
        assertChunkLineRejected(new HttpRequestDecoder(), CHUNKED_REQUEST_HEAD +
                "1;a=\"\r\n" + // chunk extension quote start
                "X\r\n" +
                "0\r\n\r\n" +
                "GET /two HTTP/1.1\r\n" +
                "Host: localhost\r\n" +
                "Transfer-Encoding: chunked\r\n\r\n" +
                "\"\r\n" + // chunk extension quote end
                "Y\r\n" +
                "0\r\n" +
                "\r\n", IllegalArgumentException.class, INVALID_CHUNK_EXTENSION);
    }

    @Test
    public void mustRejectChunkExtensionsWithLineBreaksInQuotedStringsResponse() {
        assertChunkLineRejected(new HttpResponseDecoder(), CHUNKED_RESPONSE_HEAD +
                "1;a=\"\r\n" + // chunk extension quote start
                "X\r\n" +
                "0\r\n\r\n" +
                "HTTP/1.1 200 OK\r\n" +
                "Transfer-Encoding: chunked\r\n\r\n" +
                "\"\r\n" + // chunk extension quote end
                "Y\r\n" +
                "0\r\n" +
                "\r\n", IllegalArgumentException.class, INVALID_CHUNK_EXTENSION);
    }

    @Test
    public void mustRejectChunkExtensionsWithLineBreaksInQuotedStringsSplitAcrossBuffersRequest() {
        assertChunkLineRejectedByteByByte(new HttpRequestDecoder(), CHUNKED_REQUEST_HEAD +
                "1;a=\"\r\n" +
                "X\r\n" +
                "0\r\n\r\n" +
                "GET /two HTTP/1.1\r\n" +
                "Host: localhost\r\n" +
                "Transfer-Encoding: chunked\r\n\r\n" +
                "\"\r\n" +
                "Y\r\n" +
                "0\r\n" +
                "\r\n", INVALID_CHUNK_EXTENSION);
    }

    @Test
    public void mustRejectChunkExtensionsWithLineBreaksInQuotedStringsSplitAcrossBuffersResponse() {
        assertChunkLineRejectedByteByByte(new HttpResponseDecoder(), CHUNKED_RESPONSE_HEAD +
                "1;a=\"\r\n" +
                "X\r\n" +
                "0\r\n\r\n" +
                "HTTP/1.1 200 OK\r\n" +
                "Transfer-Encoding: chunked\r\n\r\n" +
                "\"\r\n" +
                "Y\r\n" +
                "0\r\n" +
                "\r\n", INVALID_CHUNK_EXTENSION);
    }

    @Test
    public void mustParseChunkExtensionsWithQuotedStringsAndEscapesRequest() {
        assertChunkLineAccepted(new HttpRequestDecoder(), CHUNKED_REQUEST_HEAD +
                "1;a=\" \\\";\t\"\r\n" +
                "Y\r\n" +
                "0\r\n" +
                "\r\n");
    }

    @Test
    public void mustParseChunkExtensionsWithQuotedStringsAndEscapesResponse() {
        assertChunkLineAccepted(new HttpResponseDecoder(), CHUNKED_RESPONSE_HEAD +
                "1;a=\" \\\";\t\"\r\n" +
                "Y\r\n" +
                "0\r\n" +
                "\r\n");
    }

    @Test
    public void mustParseMultipleChunkExtensionsWithTokenValuesRequest() {
        // ';' must end a token value and start a new extension, not be treated as a token character.
        assertChunkLineAccepted(new HttpRequestDecoder(), CHUNKED_REQUEST_HEAD +
                "1;name1=val1;name2=val2\r\n" +
                "Y\r\n" +
                "0\r\n" +
                "\r\n");
    }

    @Test
    public void mustParseMultipleChunkExtensionsWithTokenValuesResponse() {
        assertChunkLineAccepted(new HttpResponseDecoder(), CHUNKED_RESPONSE_HEAD +
                "1;name1=val1;name2=val2\r\n" +
                "Y\r\n" +
                "0\r\n" +
                "\r\n");
    }

    @Test
    public void mustRejectChunkExtensionsWithEscapedLineBreakInQuotedStringsRequest() {
        assertChunkLineRejected(new HttpRequestDecoder(), CHUNKED_REQUEST_HEAD +
                "1;a=\" \\\n;\t\"\r\n" +
                "Y\r\n" +
                "0\r\n" +
                "\r\n", IllegalArgumentException.class, INVALID_CHUNK_LINE_SEPARATOR);
    }

    @Test
    public void mustRejectChunkExtensionsWithEscapedLineBreakInQuotedStringsResponse() {
        assertChunkLineRejected(new HttpResponseDecoder(), CHUNKED_RESPONSE_HEAD +
                "1;a=\" \\\n;\t\"\r\n" +
                "Y\r\n" +
                "0\r\n" +
                "\r\n", IllegalArgumentException.class, INVALID_CHUNK_LINE_SEPARATOR);
    }

    @Test
    public void mustRejectChunkExtensionsWithEscapedCarriageReturnInQuotedStringsRequest() {
        assertChunkLineRejected(new HttpRequestDecoder(), CHUNKED_REQUEST_HEAD +
                "1;a=\" \\\r;\t\"\r\n" +
                "Y\r\n" +
                "0\r\n" +
                "\r\n", IllegalArgumentException.class, INVALID_CHUNK_LINE_SEPARATOR);
    }

    @Test
    public void mustRejectChunkExtensionsWithEscapedCarriageReturnInQuotedStringsResponse() {
        assertChunkLineRejected(new HttpResponseDecoder(), CHUNKED_RESPONSE_HEAD +
                "1;a=\" \\\r;\t\"\r\n" +
                "Y\r\n" +
                "0\r\n" +
                "\r\n", IllegalArgumentException.class, INVALID_CHUNK_LINE_SEPARATOR);
    }

    @Test
    public void mustRejectChunkExtensionsWithEscapedCarriageReturnSplitAcrossBuffersRequest() {
        // The bare CR is the last readable byte of a buffer, so the chunk line must be re-read once more
        // data arrives and still be rejected.
        assertChunkLineRejectedByteByByte(new HttpRequestDecoder(), CHUNKED_REQUEST_HEAD +
                "1;a=\" \\\r;\t\"\r\n" +
                "Y\r\n" +
                "0\r\n" +
                "\r\n", INVALID_CHUNK_LINE_SEPARATOR);
    }

    @Test
    public void mustRejectChunkExtensionsWithEscapedCarriageReturnSplitAcrossBuffersResponse() {
        assertChunkLineRejectedByteByByte(new HttpResponseDecoder(), CHUNKED_RESPONSE_HEAD +
                "1;a=\" \\\r;\t\"\r\n" +
                "Y\r\n" +
                "0\r\n" +
                "\r\n", INVALID_CHUNK_LINE_SEPARATOR);
    }

    @Test
    public void mustRejectBareCarriageReturnInChunkExtensionsRequest() {
        // The CR and the octet following it must not be dropped silently from the last-chunk line.
        assertChunkLineRejected(new HttpRequestDecoder(), CHUNKED_REQUEST_HEAD +
                "0;\rX\r\n" +
                "\r\n", IllegalArgumentException.class, INVALID_CHUNK_LINE_SEPARATOR);
    }

    @Test
    public void mustRejectBareCarriageReturnInChunkExtensionsResponse() {
        assertChunkLineRejected(new HttpResponseDecoder(), CHUNKED_RESPONSE_HEAD +
                "0;\rX\r\n" +
                "\r\n", IllegalArgumentException.class, INVALID_CHUNK_LINE_SEPARATOR);
    }

    @Test
    public void mustRejectControlCharacterInChunkExtensionsRequest() {
        assertChunkLineRejected(new HttpRequestDecoder(), CHUNKED_REQUEST_HEAD +
                "1;\0a\r\n" +
                "Y\r\n" +
                "0\r\n" +
                "\r\n", IllegalArgumentException.class, INVALID_CHUNK_EXTENSION);
    }

    @Test
    public void mustRejectControlCharacterInChunkExtensionsResponse() {
        assertChunkLineRejected(new HttpResponseDecoder(), CHUNKED_RESPONSE_HEAD +
                "1;\0a\r\n" +
                "Y\r\n" +
                "0\r\n" +
                "\r\n", IllegalArgumentException.class, INVALID_CHUNK_EXTENSION);
    }

    @Test
    public void mustRejectControlCharacterInQuotedChunkExtensionRequest() {
        assertChunkLineRejected(new HttpRequestDecoder(), CHUNKED_REQUEST_HEAD +
                "1;a=\"\u000b\"\r\n" +
                "Y\r\n" +
                "0\r\n" +
                "\r\n", IllegalArgumentException.class, INVALID_CHUNK_EXTENSION);
    }

    @Test
    public void mustRejectChunkExtensionsWithoutValueRequest() {
        assertChunkLineRejected(new HttpRequestDecoder(), CHUNKED_REQUEST_HEAD +
                "1;a=\r\n" +
                "Y\r\n" +
                "0\r\n" +
                "\r\n", IllegalArgumentException.class, INVALID_CHUNK_EXTENSION);
    }

    @Test
    public void mustRejectChunkExtensionsWithoutValueResponse() {
        assertChunkLineRejected(new HttpResponseDecoder(), CHUNKED_RESPONSE_HEAD +
                "1;a=\r\n" +
                "Y\r\n" +
                "0\r\n" +
                "\r\n", IllegalArgumentException.class, INVALID_CHUNK_EXTENSION);
    }

    @Test
    public void mustParseChunkExtensionsWithObsTextInQuotedStringsRequest() {
        assertChunkLineAccepted(new HttpRequestDecoder(), CHUNKED_REQUEST_HEAD +
                "1;a=\"é\\ÿ\"\r\n" +
                "Y\r\n" +
                "0\r\n" +
                "\r\n");
    }

    @Test
    public void mustParseChunkExtensionsWithObsTextInQuotedStringsResponse() {
        assertChunkLineAccepted(new HttpResponseDecoder(), CHUNKED_RESPONSE_HEAD +
                "1;a=\"é\\ÿ\"\r\n" +
                "Y\r\n" +
                "0\r\n" +
                "\r\n");
    }

    @Test
    public void mustParseChunkExtensionsWithoutValueRequest() {
        assertChunkLineAccepted(new HttpRequestDecoder(), CHUNKED_REQUEST_HEAD +
                "1 ;ext;\r\n" +
                "Y\r\n" +
                "0;last\r\n" +
                "\r\n");
    }

    @Test
    public void mustParseChunkExtensionsWithoutValueResponse() {
        assertChunkLineAccepted(new HttpResponseDecoder(), CHUNKED_RESPONSE_HEAD +
                "1 ;ext;\r\n" +
                "Y\r\n" +
                "0;last\r\n" +
                "\r\n");
    }

    @Test
    public void mustParseChunkExtensionsWithQuotedStringsSplitAcrossBuffersRequest() {
        assertChunkLineAcceptedByteByByte(new HttpRequestDecoder(), CHUNKED_REQUEST_HEAD +
                "1;a=\" \\\";\t\";b=c\r\n" +
                "Y\r\n" +
                "0\r\n" +
                "\r\n");
    }

    @Test
    public void mustParseChunkExtensionsWithQuotedStringsSplitAcrossBuffersResponse() {
        assertChunkLineAcceptedByteByByte(new HttpResponseDecoder(), CHUNKED_RESPONSE_HEAD +
                "1;a=\" \\\";\t\";b=c\r\n" +
                "Y\r\n" +
                "0\r\n" +
                "\r\n");
    }

    @Test
    public void lineLengthRestrictionMustNotApplyToChunkContentsRequest() {
        lineLengthRestrictionMustNotApplyToChunkContents(new HttpRequestDecoder(), "POST /one HTTP/1.1\r\n" +
                "Host: localhost\r\n" +
                "Transfer-Encoding: chunked\r\n\r\n");
    }

    @Test
    public void lineLengthRestrictionMustNotApplyToChunkContentsResponse() {
        lineLengthRestrictionMustNotApplyToChunkContents(new HttpResponseDecoder(), "HTTP/1.1 200 OK\r\n" +
                "Host: localhost\r\n" +
                "Transfer-Encoding: chunked\r\n\r\n");
    }

    @Test
    public void mustRejectChunkSizeWithNonHexadecimalCharactersRequest() {
        assertChunkLineRejected(new HttpRequestDecoder(), "POST /one HTTP/1.1\r\n" +
                "Host: localhost\r\n" +
                "Transfer-Encoding: chunked\r\n" +
                "\r\n" +
                "test\r\n\r\n" +
                "\r\n", NumberFormatException.class, null);
    }

    @Test
    public void mustRejectChunkSizeWithNonHexadecimalCharactersResponse() {
        assertChunkLineRejected(new HttpResponseDecoder(), CHUNKED_RESPONSE_HEAD +
                "test\r\n\r\n" +
                "\r\n", NumberFormatException.class, null);
    }

    @Test
    public void mustRejectChunkSizeWithNonHexadecimalCharactersBeforeChunkExtensionsRequest() {
        assertChunkLineRejected(new HttpRequestDecoder(), CHUNKED_REQUEST_HEAD +
                "1\0;a=b\r\n" +
                "Y\r\n" +
                "0\r\n" +
                "\r\n", NumberFormatException.class, "Invalid chunk size");
    }

    @Test
    public void mustRejectChunkSizeWithNonHexadecimalCharactersBeforeChunkExtensionsResponse() {
        assertChunkLineRejected(new HttpResponseDecoder(), CHUNKED_RESPONSE_HEAD +
                "1\0;a=b\r\n" +
                "Y\r\n" +
                "0\r\n" +
                "\r\n", NumberFormatException.class, "Invalid chunk size");
    }

    private static void lineLengthRestrictionMustNotApplyToChunkContents(HttpMessageDecoder decoder, String head) {
        char[] chars = new char[10000];
        Arrays.fill(chars, 'a');
        String content = new String(chars);
        String messageStr = head +
                Integer.toHexString(chars.length) + "\r\n" +
                content + "\r\n" +
                "0\r\n\r\n";
        DecoderEmbedder<Object> embedder = new DecoderEmbedder<Object>(decoder);
        embedder.offer(ChannelBuffers.copiedBuffer(messageStr, CharsetUtil.US_ASCII));
        HttpMessage message = (HttpMessage) embedder.poll();
        assertTrue(message.isChunked()); // We parse the headers just fine.
        int contentLength = 0;
        for (;;) {
            HttpChunk chunk = (HttpChunk) embedder.poll();
            assertNotNull(chunk);
            if (chunk.isLast()) {
                break;
            }
            contentLength += chunk.getContent().readableBytes();
        }
        assertEquals(chars.length, contentLength);
        assertFalse(embedder.finish()); // And there are no other chunks parsed.
    }

    private static void assertChunkLineAccepted(HttpMessageDecoder decoder, String messageStr) {
        DecoderEmbedder<Object> embedder = new DecoderEmbedder<Object>(decoder);
        embedder.offer(ChannelBuffers.copiedBuffer(messageStr, CharsetUtil.ISO_8859_1));
        assertChunkLineAccepted(embedder);
    }

    private static void assertChunkLineAcceptedByteByByte(HttpMessageDecoder decoder, String messageStr) {
        DecoderEmbedder<Object> embedder = new DecoderEmbedder<Object>(decoder);
        offerByteByByte(embedder, messageStr);
        assertChunkLineAccepted(embedder);
    }

    private static void offerByteByByte(DecoderEmbedder<Object> embedder, String messageStr) {
        ChannelBuffer buffer = ChannelBuffers.copiedBuffer(messageStr, CharsetUtil.ISO_8859_1);
        while (buffer.readable()) {
            embedder.offer(ChannelBuffers.wrappedBuffer(new byte[] { buffer.readByte() }));
        }
    }

    private static void assertChunkLineAccepted(DecoderEmbedder<Object> embedder) {
        HttpMessage message = (HttpMessage) embedder.poll();
        assertTrue(message.isChunked()); // We parse the headers just fine.
        assertEquals(HttpHeaders.Values.CHUNKED, message.getHeader(HttpHeaders.Names.TRANSFER_ENCODING));
        HttpChunk chunk = (HttpChunk) embedder.poll(); // And we parse the chunk.
        assertEquals("Y", chunk.getContent().toString(CharsetUtil.US_ASCII));
        assertTrue(embedder.poll() instanceof HttpChunkTrailer);
        assertFalse(embedder.finish()); // And there are no other chunks parsed.
    }

    private static void assertChunkLineRejected(HttpMessageDecoder decoder, String messageStr,
            Class<? extends Exception> expectedCause, String expectedMessage) {
        DecoderEmbedder<Object> embedder = new DecoderEmbedder<Object>(decoder);
        try {
            embedder.offer(ChannelBuffers.copiedBuffer(messageStr, CharsetUtil.ISO_8859_1));
            fail("Expected CodecEmbedderException");
        } catch (CodecEmbedderException e) {
            assertChunkLineError(e, expectedCause, expectedMessage);
        }
        assertOnlyMessageHeadDecoded(embedder);
    }

    private static void assertChunkLineRejectedByteByByte(
            HttpMessageDecoder decoder, String messageStr, String expectedMessage) {
        DecoderEmbedder<Object> embedder = new DecoderEmbedder<Object>(decoder);
        try {
            offerByteByByte(embedder, messageStr);
            fail("Expected CodecEmbedderException");
        } catch (CodecEmbedderException e) {
            assertChunkLineError(e, IllegalArgumentException.class, expectedMessage);
        }
        assertOnlyMessageHeadDecoded(embedder);
    }

    private static void assertChunkLineError(
            CodecEmbedderException e, Class<? extends Exception> expectedCause, String expectedMessage) {
        assertEquals(expectedCause, e.getCause().getClass());
        if (expectedMessage != null) {
            assertEquals(expectedMessage, e.getCause().getMessage());
        }
    }

    private static void assertOnlyMessageHeadDecoded(DecoderEmbedder<Object> embedder) {
        HttpMessage message = (HttpMessage) embedder.poll();
        assertTrue(message.isChunked()); // We parse the headers just fine.
        assertEquals(HttpHeaders.Values.CHUNKED, message.getHeader(HttpHeaders.Names.TRANSFER_ENCODING));
        // The invalid chunk line produced no chunk, and nothing after it (e.g. a smuggled message) was decoded.
        assertNull(embedder.poll());
    }

    // ---------------------------------------------------------------------
    // CVE-2026-93566 / CVE-2026-93574: the chunk size must be strictly
    // validated. Whitespace around the chunk size, extra tokens after it and
    // control characters inside it used to be silently truncated, so that
    // "5 c" was read as "5" and the remaining bytes could be smuggled as a
    // second request or response.
    // Backport of netty/netty@161f9ad.
    // ---------------------------------------------------------------------

    @Test
    public void mustRejectEmptyChunkSizeRequest() {
        assertChunkSizeRejectedRequest("");
    }

    @Test
    public void mustRejectChunkSizeWithTrailingWhitespaceRequest() {
        assertChunkSizeRejectedRequest("5 ");
    }

    @Test
    public void mustRejectChunkSizeWithLeadingWhitespaceRequest() {
        assertChunkSizeRejectedRequest(" 5");
    }

    @Test
    public void mustRejectChunkSizeWithWhitespaceAndHexDigitRequest() {
        assertChunkSizeRejectedRequest("5 c");
    }

    @Test
    public void mustRejectChunkSizeWithWhitespaceAndTokenRequest() {
        assertChunkSizeRejectedRequest("5 x");
    }

    @Test
    public void mustRejectChunkSizeWithWhitespaceAndHexDigitBeforeChunkExtensionsRequest() {
        assertChunkSizeRejectedRequest("5 c;foo=bar");
    }

    @Test
    public void mustRejectChunkSizeWithLeadingWhitespaceAndHexDigitRequest() {
        assertChunkSizeRejectedRequest("  5 c");
    }

    @Test
    public void mustRejectChunkSizeWithLeadingWhitespaceAndTokenRequest() {
        assertChunkSizeRejectedRequest("  5 x");
    }

    @Test
    public void mustRejectChunkSizeWithLeadingWhitespaceAndHexDigitBeforeChunkExtensionsRequest() {
        assertChunkSizeRejectedRequest("  5 c;foo=bar");
    }

    @Test
    public void mustRejectEmptyChunkSizeResponse() {
        assertChunkSizeRejectedResponse("");
    }

    @Test
    public void mustRejectChunkSizeWithTrailingWhitespaceResponse() {
        assertChunkSizeRejectedResponse("5 ");
    }

    @Test
    public void mustRejectChunkSizeWithLeadingWhitespaceResponse() {
        assertChunkSizeRejectedResponse(" 5");
    }

    @Test
    public void mustRejectChunkSizeWithWhitespaceAndHexDigitResponse() {
        assertChunkSizeRejectedResponse("5 c");
    }

    @Test
    public void mustRejectChunkSizeWithWhitespaceAndTokenResponse() {
        assertChunkSizeRejectedResponse("5 x");
    }

    @Test
    public void mustRejectChunkSizeWithWhitespaceAndHexDigitBeforeChunkExtensionsResponse() {
        assertChunkSizeRejectedResponse("5 c;foo=bar");
    }

    @Test
    public void mustRejectChunkSizeWithLeadingWhitespaceAndHexDigitResponse() {
        assertChunkSizeRejectedResponse("  5 c");
    }

    @Test
    public void mustRejectChunkSizeWithLeadingWhitespaceAndTokenResponse() {
        assertChunkSizeRejectedResponse("  5 x");
    }

    @Test
    public void mustRejectChunkSizeWithLeadingWhitespaceAndHexDigitBeforeChunkExtensionsResponse() {
        assertChunkSizeRejectedResponse("  5 c;foo=bar");
    }

    @Test
    public void mustRejectChunkSizeWithLeadingTabRequest() {
        assertChunkSizeRejectedRequest("\t5");
    }

    @Test
    public void mustRejectChunkSizeWithTrailingTabRequest() {
        assertChunkSizeRejectedRequest("5\t");
    }

    @Test
    public void mustRejectChunkSizeWithNulRequest() {
        assertChunkSizeRejectedRequest("5\u0000");
    }

    @Test
    public void mustRejectChunkSizeWithNulAndTokenRequest() {
        assertChunkSizeRejectedRequest("5\u0000x");
    }

    @Test
    public void mustRejectChunkSizeWithLeadingControlCharacterRequest() {
        assertChunkSizeRejectedRequest("\u00015");
    }

    @Test
    public void mustRejectChunkSizeWithVerticalTabRequest() {
        assertChunkSizeRejectedRequest("5\u000b");
    }

    @Test
    public void mustRejectChunkSizeWithFormFeedBeforeChunkExtensionsRequest() {
        assertChunkSizeRejectedRequest("5\u000c;foo=bar");
    }

    @Test
    public void mustRejectChunkSizeWithUnitSeparatorRequest() {
        assertChunkSizeRejectedRequest("5\u001f");
    }

    @Test
    public void mustRejectChunkSizeWithDeleteCharacterRequest() {
        assertChunkSizeRejectedRequest("5\u007f");
    }

    @Test
    public void mustRejectChunkSizeWithBareCarriageReturnRequest() {
        assertBareCarriageReturnRejectedRequest("5\rX");
    }

    @Test
    public void mustRejectChunkSizeWithTrailingBareCarriageReturnRequest() {
        assertBareCarriageReturnRejectedRequest("5\r");
    }

    @Test
    public void mustRejectLastChunkSizeWithBareCarriageReturnRequest() {
        assertBareCarriageReturnRejectedRequest("0\rX");
    }

    @Test
    public void mustRejectChunkSizeWithPlusSignRequest() {
        assertChunkSizeRejectedRequest("+5");
    }

    @Test
    public void mustRejectChunkSizeWithMinusSignRequest() {
        assertChunkSizeRejectedRequest("-0");
    }

    @Test
    public void mustRejectChunkSizeWithHexPrefixRequest() {
        assertChunkSizeRejectedRequest("0x5");
    }

    @Test
    public void mustRejectChunkSizeThatWouldCauseOverflowRequest() {
        assertChunkSizeRejected(new HttpRequestDecoder(), chunkSizeSmugglingRequest("80000000"),
                NumberFormatException.class, "Chunk size overflow");
    }

    @Test
    public void mustRejectBareCarriageReturnInLastChunkExtensionsRequest() {
        // The bare CR after the ';' must be rejected (by the strict chunk start line reader), so that the
        // smuggled request is never decoded.
        assertBareCarriageReturnRejectedRequest("0;\rX");
    }

    @Test
    public void mustRejectChunkSizeWithNulResponse() {
        assertChunkSizeRejectedResponse("5\u0000");
    }

    @Test
    public void mustRejectChunkSizeWithBareCarriageReturnResponse() {
        assertBareCarriageReturnRejectedResponse("5\rX");
    }

    @Test
    public void mustRejectLastChunkSizeWithBareCarriageReturnResponse() {
        assertBareCarriageReturnRejectedResponse("0\rX");
    }

    @Test
    public void mustRejectBareCarriageReturnInLastChunkExtensionsResponse() {
        assertBareCarriageReturnRejectedResponse("0;\rX");
    }

    @Test
    public void mustParseChunkSizeWithChunkExtensionsRequest() {
        assertChunkSizeAccepted(new HttpRequestDecoder(), CHUNKED_REQUEST_HEAD, "5;foo=bar", "hello");
    }

    @Test
    public void mustParseChunkSizeWithWhitespaceBeforeChunkExtensionsRequest() {
        assertChunkSizeAccepted(new HttpRequestDecoder(), CHUNKED_REQUEST_HEAD, "5 \t;foo=bar", "hello");
    }

    @Test
    public void mustParseChunkSizeWithWhitespaceBeforeChunkExtensionsResponse() {
        assertChunkSizeAccepted(new HttpResponseDecoder(), CHUNKED_RESPONSE_HEAD, "5\t ;foo=bar", "hello");
    }

    @Test
    public void mustParseChunkSizeWithLeadingZerosRequest() {
        assertChunkSizeAccepted(new HttpRequestDecoder(), CHUNKED_REQUEST_HEAD, "00005", "hello");
    }

    @Test
    public void mustParseChunkSizeWithLowerAndUpperCaseHexDigitsRequest() {
        assertChunkSizeAccepted(new HttpRequestDecoder(), CHUNKED_REQUEST_HEAD, "a", "0123456789");
        assertChunkSizeAccepted(new HttpRequestDecoder(), CHUNKED_REQUEST_HEAD, "A", "0123456789");
        assertChunkSizeAccepted(new HttpRequestDecoder(), CHUNKED_REQUEST_HEAD, "0F", "0123456789abcde");
    }

    @Test
    public void mustParseChunkSizeWithWhitespaceBeforeChunkExtensionsSplitAcrossBuffersRequest() {
        assertChunkLineAcceptedByteByByte(new HttpRequestDecoder(), CHUNKED_REQUEST_HEAD +
                "1 \t;foo=bar\r\n" +
                "Y\r\n" +
                "0\r\n" +
                "\r\n");
    }

    private static String chunkSizeSmugglingRequest(String chunkSizeLine) {
        return "POST / HTTP/1.1\r\n" +
                "Host: example\r\n" +
                "Transfer-Encoding: chunked\r\n" +
                "\r\n" +
                chunkSizeLine + "\r\n" +
                "GPOST\r\n" +
                "0\r\n" +
                "\r\n" +
                "GET /smuggled HTTP/1.1\r\n" +
                "Host: example\r\n" +
                "\r\n";
    }

    private static String chunkSizeSmugglingResponse(String chunkSizeLine) {
        return "HTTP/1.1 200 OK\r\n" +
                "Transfer-Encoding: chunked\r\n" +
                "\r\n" +
                chunkSizeLine + "\r\n" + // malformed chunk size
                "GPOST\r\n" +
                "0\r\n" +
                "\r\n" +
                "HTTP/1.1 200 smuggled\r\n" +
                "Host: example\r\n" +
                "\r\n";
    }

    private static void assertChunkSizeRejectedRequest(String chunkSizeLine) {
        HttpRequest request = (HttpRequest) assertChunkSizeRejected(
                new HttpRequestDecoder(), chunkSizeSmugglingRequest(chunkSizeLine),
                NumberFormatException.class, "chunk size");
        // The request headers parse fine.
        assertEquals(HttpVersion.HTTP_1_1, request.getProtocolVersion());
        assertEquals(HttpMethod.POST, request.getMethod());
    }

    private static void assertChunkSizeRejectedResponse(String chunkSizeLine) {
        HttpResponse response = (HttpResponse) assertChunkSizeRejected(
                new HttpResponseDecoder(), chunkSizeSmugglingResponse(chunkSizeLine),
                NumberFormatException.class, "chunk size");
        // The response headers parse fine.
        assertEquals(HttpVersion.HTTP_1_1, response.getProtocolVersion());
        assertEquals(HttpResponseStatus.OK, response.getStatus());
    }

    private static void assertBareCarriageReturnRejectedRequest(String chunkSizeLine) {
        // A bare CR is never part of a chunk start line: the line reader rejects it before the chunk size
        // or the chunk extensions are parsed.
        assertChunkSizeRejected(new HttpRequestDecoder(), chunkSizeSmugglingRequest(chunkSizeLine),
                IllegalArgumentException.class, INVALID_CHUNK_LINE_SEPARATOR);
    }

    private static void assertBareCarriageReturnRejectedResponse(String chunkSizeLine) {
        assertChunkSizeRejected(new HttpResponseDecoder(), chunkSizeSmugglingResponse(chunkSizeLine),
                IllegalArgumentException.class, INVALID_CHUNK_LINE_SEPARATOR);
    }

    private static HttpMessage assertChunkSizeRejected(HttpMessageDecoder decoder, String messageStr,
            Class<? extends Exception> expectedCause, String expectedMessage) {
        DecoderEmbedder<Object> embedder = new DecoderEmbedder<Object>(decoder);
        try {
            embedder.offer(ChannelBuffers.copiedBuffer(messageStr, CharsetUtil.ISO_8859_1));
            fail("Expected CodecEmbedderException");
        } catch (CodecEmbedderException e) {
            // The malformed chunk-size line must be rejected, not truncated at the whitespace.
            Throwable cause = e.getCause();
            assertEquals(String.valueOf(cause), expectedCause, cause.getClass());
            assertTrue(cause.getMessage(), cause.getMessage().contains(expectedMessage));
        }

        HttpMessage message = (HttpMessage) embedder.poll();
        assertTrue(message.isChunked());

        // Nothing after the failed chunk may be surfaced as a chunk or as a second, smuggled message.
        assertNull(embedder.poll());
        try {
            embedder.finish();
        } catch (CodecEmbedderException e) {
            // Closing the connection lets the decoder look at the remaining bytes once more. It is still
            // positioned at the malformed chunk-size line, so it must fail again instead of decoding it.
            assertEquals(String.valueOf(e.getCause()), expectedCause, e.getCause().getClass());
        }
        assertNull(embedder.poll());
        return message;
    }

    private static void assertChunkSizeAccepted(
            HttpMessageDecoder decoder, String head, String chunkSizeLine, String data) {
        String messageStr = head + chunkSizeLine + "\r\n" + data + "\r\n" + "0\r\n\r\n";
        DecoderEmbedder<Object> embedder = new DecoderEmbedder<Object>(decoder);
        embedder.offer(ChannelBuffers.copiedBuffer(messageStr, CharsetUtil.ISO_8859_1));
        HttpMessage message = (HttpMessage) embedder.poll();
        assertTrue(message.isChunked());
        HttpChunk chunk = (HttpChunk) embedder.poll();
        assertEquals(data, chunk.getContent().toString(CharsetUtil.US_ASCII));
        assertTrue(embedder.poll() instanceof HttpChunkTrailer);
        assertFalse(embedder.finish());
    }

    // ---------------------------------------------------------------------
    // CVE-2026-42585: Transfer-Encoding framing must follow RFC 9112. A
    // request whose final transfer coding is not 'chunked' must be rejected,
    // 'chunked' must be the last coding and must not be applied more than
    // once, and a 'chunked' coding inside a comma-separated list must be
    // honoured for framing.
    // See https://datatracker.ietf.org/doc/html/rfc9112#name-message-body-length
    // ---------------------------------------------------------------------

    @Test
    public void testInvalidTransferEncodingFramingChunkedIdentity() {
        testInvalidTransferEncodingFraming("Transfer-Encoding: chunked, identity\r\nContent-Length: 1\r\n");
    }

    @Test
    public void testInvalidTransferEncodingFramingChunkedThenGzipField() {
        testInvalidTransferEncodingFraming("Transfer-Encoding: chunked\r\nTransfer-Encoding: gzip\r\n");
    }

    @Test
    public void testInvalidTransferEncodingFramingChunkedGzipTrailingComma() {
        testInvalidTransferEncodingFraming("Transfer-Encoding: chunked, gzip,\r\n");
    }

    @Test
    public void testInvalidTransferEncodingFramingChunkedXchunked() {
        testInvalidTransferEncodingFraming("Transfer-Encoding: chunked, xchunked\r\n");
    }

    @Test
    public void testInvalidTransferEncodingFramingGzipOnly() {
        testInvalidTransferEncodingFraming("Transfer-Encoding: gzip\r\n");
    }

    @Test
    public void testInvalidTransferEncodingFramingSpaceSeparated() {
        testInvalidTransferEncodingFraming("Transfer-Encoding: chunked gzip\r\nContent-Length: 1\r\n");
    }

    @Test
    public void testInvalidTransferEncodingFramingChunkedTwice() {
        testInvalidTransferEncodingFraming("Transfer-Encoding: chunked, chunked\r\n");
    }

    @Test
    public void testInvalidTransferEncodingFramingChunkedGzipChunked() {
        testInvalidTransferEncodingFraming("Transfer-Encoding: chunked, gzip, chunked\r\n");
    }

    @Test
    public void testInvalidTransferEncodingFramingChunkedTwiceInSeparateFields() {
        testInvalidTransferEncodingFraming("Transfer-Encoding: chunked\r\nTransfer-Encoding: chunked\r\n");
    }

    @Test
    public void testInvalidTransferEncodingFramingChunkedTwiceMixedCase() {
        testInvalidTransferEncodingFraming("Transfer-Encoding: Chunked, , CHUNKED,\r\n");
    }

    @Test
    public void testInvalidTransferEncodingFramingChunkedWithParameter() {
        testInvalidTransferEncodingFraming("Transfer-Encoding: chunked;foo=bar\r\n");
    }

    private static void testInvalidTransferEncodingFraming(String headers) {
        testInvalidHeaders0("GET /some/path HTTP/1.1\r\n" + headers + "Host: netty.io\r\n\r\n");
    }

    @Test
    public void testChunkedLastInMultiLineTransferEncoding() {
        testChunkedLastInMultiLineTransferEncoding(
                "Transfer-Encoding: gzip\r\nTransfer-Encoding: chunked\r\n");
    }

    @Test
    public void testChunkedLastInMultiLineTransferEncodingTrailingComma() {
        testChunkedLastInMultiLineTransferEncoding(
                "Transfer-Encoding: gzip\r\nTransfer-Encoding: chunked,\r\n");
    }

    @Test
    public void testChunkedLastInMultiLineTransferEncodingEmptyCodings() {
        testChunkedLastInMultiLineTransferEncoding(
                "Transfer-Encoding: chunked\r\nTransfer-Encoding: , \t,\r\n");
    }

    private static void testChunkedLastInMultiLineTransferEncoding(String transferEncodingHeaders) {
        String requestStr = "GET /some/path HTTP/1.1\r\n" +
                transferEncodingHeaders +
                "Host: netty.io\r\n\r\n" +
                "0\r\n\r\n";
        DecoderEmbedder<Object> embedder = new DecoderEmbedder<Object>(new HttpRequestDecoder());
        embedder.offer(ChannelBuffers.copiedBuffer(requestStr, CharsetUtil.US_ASCII));

        Object msg = embedder.poll();
        assertTrue(msg instanceof HttpRequest);
        HttpRequest request = (HttpRequest) msg;
        assertTrue(request.isChunked());
        assertEquals(2, request.getHeaders(HttpHeaders.Names.TRANSFER_ENCODING).size());
        assertTrue(embedder.poll() instanceof HttpChunkTrailer);
        assertFalse(embedder.finish());
    }

    // A 'chunked' coding that is not the last one must never be used for framing, whatever the
    // protocol version. For HTTP/1.0 the message is now rejected even earlier, because the
    // Transfer-Encoding header is not allowed at all before HTTP/1.1 (CVE-2026-42581).
    @Test
    public void testChunkedNotLastInTransferEncodingHttp10() {
        String requestStr = "GET /some/path HTTP/1.0\r\n" +
                "Transfer-Encoding: chunked, identity\r\n" +
                "Content-Length: 1\r\n" +
                "Host: netty.io\r\n\r\n" +
                "a";
        testInvalidHeaders0(requestStr);
    }

    // Companion to the test above: confirms the fix isn't tied to identity being a no-op
    // by using a real trailing encoding (gzip) instead.
    @Test
    public void testChunkedNotLastInTransferEncodingHttp10NonNoOpEncoding() {
        String requestStr = "GET /some/path HTTP/1.0\r\n" +
                "Transfer-Encoding: chunked, gzip\r\n" +
                "Content-Length: 1\r\n" +
                "Host: netty.io\r\n\r\n" +
                "a";
        testInvalidHeaders0(requestStr);
    }

    // A final 'chunked' coding inside a comma-separated list must frame the body as chunked.
    @Test
    public void testChunkedLastInCommaSeparatedTransferEncoding() {
        String requestStr = "POST /some/path HTTP/1.1\r\n" +
                "Transfer-Encoding: gzip, chunked\r\n" +
                "Host: netty.io\r\n\r\n" +
                "0\r\n\r\n";
        DecoderEmbedder<Object> embedder = new DecoderEmbedder<Object>(new HttpRequestDecoder());
        embedder.offer(ChannelBuffers.copiedBuffer(requestStr, CharsetUtil.US_ASCII));

        Object msg = embedder.poll();
        assertTrue(msg instanceof HttpRequest);
        HttpRequest request = (HttpRequest) msg;
        assertTrue(request.isChunked());
        assertTrue(embedder.poll() instanceof HttpChunkTrailer);
        assertFalse(embedder.finish());
    }

    // ... and must never fall back to the Content-Length framing: since CVE-2026-42581 a
    // Content-Length next to the Transfer-Encoding header gets the message rejected.
    @Test
    public void testChunkedLastInCommaSeparatedTransferEncodingWithContentLength() {
        String requestStr = "POST /some/path HTTP/1.1\r\n" +
                "Transfer-Encoding: gzip, chunked\r\n" +
                "Content-Length: 5\r\n" +
                "Host: netty.io\r\n\r\n" +
                "0\r\n\r\n";
        assertContentLengthNotAllowed(new HttpRequestDecoder(), requestStr);
    }

    @Test
    public void testResponseChunkedNotLastInTransferEncoding() {
        String responseStr = "HTTP/1.1 200 OK\r\n" +
                "Transfer-Encoding: chunked, gzip\r\n\r\n";
        testInvalidHeaders0(new HttpResponseDecoder(), responseStr);
    }

    @Test
    public void testResponseChunkedLastInCommaSeparatedTransferEncoding() {
        String responseStr = "HTTP/1.1 200 OK\r\n" +
                "Transfer-Encoding: gzip, chunked\r\n\r\n" +
                "0\r\n\r\n";
        DecoderEmbedder<Object> embedder = new DecoderEmbedder<Object>(new HttpResponseDecoder());
        embedder.offer(ChannelBuffers.copiedBuffer(responseStr, CharsetUtil.US_ASCII));

        Object msg = embedder.poll();
        assertTrue(msg instanceof HttpResponse);
        assertTrue(((HttpResponse) msg).isChunked());
        assertTrue(embedder.poll() instanceof HttpChunkTrailer);
        assertFalse(embedder.finish());
    }

    // Unlike requests, responses may be delimited by closing the connection, so a
    // final transfer coding other than 'chunked' is not rejected for them.
    @Test
    public void testResponseTransferEncodingWithoutChunked() {
        String responseStr = "HTTP/1.1 200 OK\r\n" +
                "Connection: close\r\n" +
                "Transfer-Encoding: gzip\r\n\r\n" +
                "hello";
        DecoderEmbedder<Object> embedder = new DecoderEmbedder<Object>(new HttpResponseDecoder());
        embedder.offer(ChannelBuffers.copiedBuffer(responseStr, CharsetUtil.US_ASCII));

        Object msg = embedder.poll();
        assertTrue(msg instanceof HttpResponse);
        HttpResponse response = (HttpResponse) msg;
        assertEquals("gzip", response.getHeader(HttpHeaders.Names.TRANSFER_ENCODING));
        assertFalse(response.containsHeader(HttpHeaders.Names.CONTENT_LENGTH));
        Object chunk = embedder.poll();
        assertTrue(chunk instanceof HttpChunk);
        assertEquals("hello", ((HttpChunk) chunk).getContent().toString(CharsetUtil.US_ASCII));
        embedder.finish();
    }

    // ---------------------------------------------------------------------
    // CVE-2026-42581 (GHSA-xxqh-mfjm-7mv9): RFC 9112 does not allow the
    // Transfer-Encoding header in messages older than HTTP/1.1, and an
    // HTTP/1.1 message carrying both Transfer-Encoding and Content-Length is
    // rejected instead of having its Content-Length silently removed, so that
    // Netty and a front-end proxy cannot disagree on where a message ends.
    // See https://www.rfc-editor.org/rfc/rfc9112.html#section-6.1
    // Backport of netty/netty@84530fa.
    // ---------------------------------------------------------------------

    @Test
    public void testContentLengthHeaderAndChunkedHttp11Smuggling() {
        // A front-end framing by the Content-Length sees one request, while the chunked framing ends right
        // before the smuggled one.
        String body = "0\r\n\r\n" +
                "GET /smuggled HTTP/1.1\r\n" +
                "Host: example.com\r\n\r\n";
        String requestStr = "POST / HTTP/1.1\r\n" +
                "Host: example.com\r\n" +
                "Content-Length: " + body.length() + "\r\n" +
                "Transfer-Encoding: chunked\r\n\r\n" +
                body;
        assertContentLengthNotAllowed(new HttpRequestDecoder(), requestStr);
    }

    @Test
    public void testContentLengthHeaderAndChunkedHttp10() {
        String requestStr = "POST / HTTP/1.0\r\n" +
                "Host: example.com\r\n" +
                "Connection: close\r\n" +
                "Content-Length: 5\r\n" +
                "Transfer-Encoding: chunked\r\n\r\n" +
                "0\r\n\r\n";
        assertTransferEncodingNotAllowed(new HttpRequestDecoder(), requestStr);
    }

    @Test
    public void testContentLengthHeaderAndChunkedHttp10Response() {
        String responseStr = "HTTP/1.0 200 OK\r\n" +
                "Content-Length: 5\r\n" +
                "Transfer-Encoding: chunked\r\n\r\n" +
                "0\r\n\r\n";
        assertTransferEncodingNotAllowed(new HttpResponseDecoder(), responseStr);
    }

    @Test
    public void testContentLengthHeaderAndChunkedHttp10Smuggling() {
        // Content-Length says there is no body, while the chunked body carries a second request.
        String smuggled = "GET /smuggled HTTP/1.0\r\n" +
                "Host: example.com\r\n\r\n";
        String requestStr = "POST / HTTP/1.0\r\n" +
                "Host: example.com\r\n" +
                "Content-Length: 0\r\n" +
                "Transfer-Encoding: chunked\r\n\r\n" +
                Integer.toHexString(smuggled.length()) + "\r\n" +
                smuggled + "\r\n" +
                "0\r\n\r\n";
        assertTransferEncodingNotAllowed(new HttpRequestDecoder(), requestStr);
    }

    @Test
    public void testTransferEncodingAndContentLengthHttp10DoesNotAllowRequestSmuggling() {
        // Content-Length says there is no body, while the chunked body carries "GPOST".
        String requestStr = "POST /api HTTP/1.0\r\n" +
                "Host: localhost\r\n" +
                "Transfer-Encoding: chunked\r\n" +
                "Content-Length: 0\r\n\r\n" +
                "5\r\n" +
                "GPOST\r\n" +
                "0\r\n\r\n";
        assertTransferEncodingNotAllowed(new HttpRequestDecoder(), requestStr);
    }

    @Test
    public void testTransferEncodingHttp10() {
        String requestStr = "POST / HTTP/1.0\r\n" +
                "Host: example.com\r\n" +
                "Transfer-Encoding: chunked\r\n\r\n" +
                "0\r\n\r\n";
        assertTransferEncodingNotAllowed(new HttpRequestDecoder(), requestStr);
    }

    @Test
    public void testTransferEncodingHttp10Response() {
        String responseStr = "HTTP/1.0 200 OK\r\n" +
                "Transfer-Encoding: chunked\r\n\r\n" +
                "0\r\n\r\n";
        assertTransferEncodingNotAllowed(new HttpResponseDecoder(), responseStr);
    }

    @Test
    public void testTransferEncodingWithoutChunkedHttp10Response() {
        String responseStr = "HTTP/1.0 200 OK\r\n" +
                "Transfer-Encoding: gzip\r\n\r\n" +
                "hello";
        assertTransferEncodingNotAllowed(new HttpResponseDecoder(), responseStr);
    }

    @Test
    public void testTransferEncodingHttp09() {
        String requestStr = "POST / HTTP/0.9\r\n" +
                "Host: example.com\r\n" +
                "Transfer-Encoding: chunked\r\n\r\n" +
                "0\r\n\r\n";
        assertTransferEncodingNotAllowed(new HttpRequestDecoder(), requestStr);
    }

    @Test
    public void testChunkedHttp11WithoutContentLength() {
        String requestStr = "POST / HTTP/1.1\r\n" +
                "Host: example.com\r\n" +
                "Transfer-Encoding: chunked\r\n\r\n" +
                "1\r\n" +
                "a\r\n" +
                "0\r\n\r\n";
        DecoderEmbedder<Object> embedder = new DecoderEmbedder<Object>(new HttpRequestDecoder());
        embedder.offer(ChannelBuffers.copiedBuffer(requestStr, CharsetUtil.US_ASCII));
        HttpRequest request = (HttpRequest) embedder.poll();
        assertTrue(request.isChunked());
        assertEquals(HttpHeaders.Values.CHUNKED, request.getHeader(HttpHeaders.Names.TRANSFER_ENCODING));
        HttpChunk chunk = (HttpChunk) embedder.poll();
        assertEquals("a", chunk.getContent().toString(CharsetUtil.US_ASCII));
        assertTrue(embedder.poll() instanceof HttpChunkTrailer);
        assertNull(embedder.poll());
        assertFalse(embedder.finish());
    }

    @Test
    public void testChunkedHttp11WithoutContentLengthResponse() {
        String responseStr = "HTTP/1.1 200 OK\r\n" +
                "Transfer-Encoding: chunked\r\n\r\n" +
                "1\r\n" +
                "a\r\n" +
                "0\r\n\r\n";
        DecoderEmbedder<Object> embedder = new DecoderEmbedder<Object>(new HttpResponseDecoder());
        embedder.offer(ChannelBuffers.copiedBuffer(responseStr, CharsetUtil.US_ASCII));
        HttpResponse response = (HttpResponse) embedder.poll();
        assertTrue(response.isChunked());
        HttpChunk chunk = (HttpChunk) embedder.poll();
        assertEquals("a", chunk.getContent().toString(CharsetUtil.US_ASCII));
        assertTrue(embedder.poll() instanceof HttpChunkTrailer);
        assertNull(embedder.poll());
        assertFalse(embedder.finish());
    }

    @Test
    public void testContentLengthHeaderAndChunkedHttp11Rfc7230Override() {
        // The RFC 7230 behaviour can still be restored by overriding handleTransferEncodingChunkedWithContentLength.
        String requestStr = "POST / HTTP/1.1\r\n" +
                "Host: example.com\r\n" +
                "Content-Length: 5\r\n" +
                "Transfer-Encoding: chunked\r\n\r\n" +
                "0\r\n\r\n";
        DecoderEmbedder<Object> embedder = new DecoderEmbedder<Object>(newRfc7230RequestDecoder());
        embedder.offer(ChannelBuffers.copiedBuffer(requestStr, CharsetUtil.US_ASCII));
        HttpRequest request = (HttpRequest) embedder.poll();
        assertTrue(request.isChunked());
        assertEquals(HttpHeaders.Values.CHUNKED, request.getHeader(HttpHeaders.Names.TRANSFER_ENCODING));
        assertFalse(request.containsHeader(HttpHeaders.Names.CONTENT_LENGTH));
        assertTrue(embedder.poll() instanceof HttpChunkTrailer);
        assertFalse(embedder.finish());
    }

    @Test
    public void testContentLengthHeaderAndChunkedHttp10Rfc7230Override() {
        // Overriding handleTransferEncodingChunkedWithContentLength never makes Transfer-Encoding legal before HTTP/1.1.
        String requestStr = "POST / HTTP/1.0\r\n" +
                "Host: example.com\r\n" +
                "Content-Length: 5\r\n" +
                "Transfer-Encoding: chunked\r\n\r\n" +
                "0\r\n\r\n";
        assertTransferEncodingNotAllowed(newRfc7230RequestDecoder(), requestStr);
    }

    private static HttpRequestDecoder newRfc7230RequestDecoder() {
        return new HttpRequestDecoder() {
            @Override
            protected void handleTransferEncodingChunkedWithContentLength(HttpMessage message) {
                message.removeHeader(HttpHeaders.Names.CONTENT_LENGTH);
            }
        };
    }

    private static void assertTransferEncodingNotAllowed(HttpMessageDecoder decoder, String messageStr) {
        assertMessageRejected(decoder, messageStr,
                "The Transfer-Encoding header is only allowed in HTTP/1.1 or newer");
    }

    private static void assertContentLengthNotAllowed(HttpMessageDecoder decoder, String messageStr) {
        assertMessageRejected(decoder, messageStr,
                "Content-Length are not allowed in HTTP/1.1 messages that contains a Transfer-Encoding header.");
    }

    private static void assertMessageRejected(HttpMessageDecoder decoder, String messageStr, String expectedMessage) {
        DecoderEmbedder<Object> embedder = new DecoderEmbedder<Object>(decoder);
        try {
            embedder.offer(ChannelBuffers.copiedBuffer(messageStr, CharsetUtil.US_ASCII));
            fail("Expected CodecEmbedderException");
        } catch (CodecEmbedderException e) {
            assertTrue(e.getCause() instanceof IllegalArgumentException);
            assertEquals(expectedMessage, e.getCause().getMessage());
        }
        // Neither the rejected message nor anything after it (e.g. a smuggled message) was decoded.
        assertNull(embedder.poll());
    }

    private static void testInvalidHeaders0(String requestStr) {
        testInvalidHeaders0(new HttpRequestDecoder(), requestStr);
    }

    private static void testInvalidHeaders0(HttpMessageDecoder decoder, String messageStr) {
        DecoderEmbedder<Object> embedder = new DecoderEmbedder<Object>(decoder);
        try {
            embedder.offer(ChannelBuffers.copiedBuffer(messageStr, CharsetUtil.US_ASCII));
            fail("Expected CodecEmbedderException");
        } catch (CodecEmbedderException e) {
            assertTrue(e.getCause() instanceof IllegalArgumentException);
        }
    }

    private static void assertNoColonFound(HttpMessageDecoder decoder, String message) {
        DecoderEmbedder<Object> embedder = new DecoderEmbedder<Object>(decoder);
        try {
            embedder.offer(ChannelBuffers.copiedBuffer(message, CharsetUtil.US_ASCII));
            fail("Expected CodecEmbedderException");
        } catch (CodecEmbedderException e) {
            assertTrue(e.getCause() instanceof IllegalArgumentException);
            assertEquals("No colon found", e.getCause().getMessage());
        }
    }

    private static void testInvalidRequestHeaders0(ChannelBuffer requestBuffer) {
        DecoderEmbedder<Object> embedder = new DecoderEmbedder<Object>(new HttpRequestDecoder());
        try {
            embedder.offer(requestBuffer);
            fail("Expected CodecEmbedderException");
        } catch (CodecEmbedderException e) {
            assertTrue(e.getCause() instanceof IllegalArgumentException);
        }
    }

    private static void testInvalidResponseHeaders0(ChannelBuffer responseBuffer) {
        DecoderEmbedder<Object> embedder = new DecoderEmbedder<Object>(new HttpResponseDecoder());
        try {
            embedder.offer(responseBuffer);
            fail("Expected CodecEmbedderException");
        } catch (CodecEmbedderException e) {
            assertTrue(e.getCause() instanceof IllegalArgumentException);
        }
    }
}
