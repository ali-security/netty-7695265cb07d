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
package org.jboss.netty.handler.codec.compression;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.jboss.netty.buffer.ChannelBuffer;
import org.jboss.netty.buffer.ChannelBuffers;
import org.jboss.netty.handler.codec.embedder.CodecEmbedderException;
import org.jboss.netty.handler.codec.embedder.DecoderEmbedder;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Random;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.GZIPOutputStream;

import org.junit.Test;

/**
 * Tests for the {@code maxAllocation} decompression-bomb guard that was backported from
 * upstream Netty PR netty/netty#9924 (CVE-2020-11612 / sonatype-2020-0029).
 */
public class ZlibDecoderTest {

    private static final byte[] BYTES_LARGE = new byte[1024 * 1024];
    private static final byte[] BYTES_LARGE2;

    static {
        Random rand = new Random();
        rand.nextBytes(BYTES_LARGE);

        StringBuilder text = new StringBuilder();
        while (text.length() < 4096) {
            text.append("<p>Lorem ipsum dolor sit amet, consectetur adipiscing elit, sed do eiusmod tempor ");
            text.append("incididunt ut labore et dolore magna aliqua. ").append(text.length()).append("</p>\n");
        }
        try {
            BYTES_LARGE2 = text.toString().getBytes("UTF-8");
        } catch (IOException e) {
            throw new Error(e);
        }
    }

    @Test
    public void testInvalidMaxAllocation() {
        try {
            new ZlibDecoder(-1);
            fail("expected IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            // ok
        }
    }

    @Test
    public void testInvalidMaxAllocationWithWrapperOrDictionary() {
        try {
            new ZlibDecoder(ZlibWrapper.GZIP, -1);
            fail("expected IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            // ok
        }
        try {
            new ZlibDecoder(new byte[] { 1, 2, 3 }, -1);
            fail("expected IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            // ok
        }
    }

    @Test
    public void testDecompressWithinMaxAllocation() throws Exception {
        byte[] payload = "Hello, world!".getBytes("UTF-8");
        byte[] compressed = deflate(payload);

        DecoderEmbedder<ChannelBuffer> embedder =
                new DecoderEmbedder<ChannelBuffer>(new ZlibDecoder(ZlibWrapper.ZLIB, 1024));
        embedder.offer(ChannelBuffers.wrappedBuffer(compressed));
        embedder.finish();
        ChannelBuffer out = embedder.poll();
        assertNotNull(out);
        byte[] decompressed = new byte[out.readableBytes()];
        out.readBytes(decompressed);
        assertArrayEquals(payload, decompressed);
    }

    @Test
    public void testMaxAllocation() throws Exception {
        int maxAllocation = 1024;
        DecoderEmbedder<ChannelBuffer> embedder =
                new DecoderEmbedder<ChannelBuffer>(new ZlibDecoder(ZlibWrapper.ZLIB, maxAllocation));

        try {
            embedder.offer(ChannelBuffers.wrappedBuffer(deflate(BYTES_LARGE)));
            fail("decompressed size > maxAllocation, so should have thrown exception");
        } catch (CodecEmbedderException e) {
            Throwable cause = e.getCause();
            assertTrue("expected CompressionException but was: " + cause,
                    cause instanceof CompressionException);
            assertTrue(cause.getMessage().startsWith("Decompression buffer has reached maximum size"));
        }
    }

    @Test
    public void testNoMaxAllocationByDefault() throws Exception {
        // The original constructors keep their unlimited behaviour.
        assertArrayEquals(BYTES_LARGE, decodeInChunks(
                new ZlibDecoder(ZlibWrapper.ZLIB), deflate(BYTES_LARGE), Integer.MAX_VALUE));
        assertArrayEquals(BYTES_LARGE, decodeInChunks(
                new ZlibDecoder(), deflate(BYTES_LARGE), Integer.MAX_VALUE));
        assertArrayEquals(BYTES_LARGE, decodeInChunks(
                new ZlibDecoder(ZlibWrapper.ZLIB, 0), deflate(BYTES_LARGE), Integer.MAX_VALUE));
    }

    @Test
    public void testMaxAllocationWithInputSplitAcrossReads() throws Exception {
        Object[][] cases = {
                { ZlibWrapper.ZLIB, 2 }, { ZlibWrapper.ZLIB, 64 }, { ZlibWrapper.GZIP, 64 },
                { ZlibWrapper.NONE, 64 }, { ZlibWrapper.ZLIB, 512 }, { ZlibWrapper.GZIP, 512 },
                { ZlibWrapper.NONE, 512 }, { ZlibWrapper.ZLIB_OR_NONE, 512 } };
        for (Object[] c: cases) {
            ZlibWrapper wrapper = (ZlibWrapper) c[0];
            int maxAllocation = (Integer) c[1];

            // The whole output is smaller than maxAllocation, so no read can fill the buffer.
            byte[] data = copyOf(BYTES_LARGE2, Math.min(maxAllocation - 1, BYTES_LARGE2.length));
            byte[] compressed = compress(wrapper, data);

            String message = wrapper + ", " + maxAllocation;
            assertArrayEquals(message, data,
                    decodeInChunks(new ZlibDecoder(wrapper, maxAllocation), compressed, compressed.length));
            assertArrayEquals(message, data,
                    decodeInChunks(new ZlibDecoder(wrapper, maxAllocation), compressed, compressed.length / 2 + 1));
            assertArrayEquals(message, data,
                    decodeInChunks(new ZlibDecoder(wrapper, maxAllocation), compressed, 1));
        }
    }

    @Test
    public void testMaxAllocationWithIncompressibleInputInOneRead() throws Exception {
        for (int size: new int[] { 600, 1000, 1024 }) {
            // Random bytes do not compress, so the input is about as long as the output.
            byte[] data = copyOf(BYTES_LARGE, size);
            byte[] compressed = compress(ZlibWrapper.ZLIB, data);

            assertArrayEquals(String.valueOf(size), data,
                    decodeInChunks(new ZlibDecoder(ZlibWrapper.ZLIB, 1024), compressed, compressed.length));
        }
    }

    @Test
    public void testMaxAllocationStillLimitsOutputOfOneRead() throws Exception {
        Object[][] cases = {
                { ZlibWrapper.ZLIB, 64 }, { ZlibWrapper.GZIP, 64 }, { ZlibWrapper.NONE, 64 },
                { ZlibWrapper.ZLIB_OR_NONE, 64 }, { ZlibWrapper.ZLIB, 512 } };
        for (Object[] c: cases) {
            ZlibWrapper wrapper = (ZlibWrapper) c[0];
            int maxAllocation = (Integer) c[1];

            // A small input whose output is far larger than maxAllocation is still rejected.
            byte[] compressed = compress(wrapper, new byte[65536]);
            ZlibDecoder decoder = new ZlibDecoder(wrapper, maxAllocation);
            assertMaxAllocationExceeded(wrapper + ", " + maxAllocation, decoder, compressed);
        }
    }

    @Test
    public void testMaxAllocationLimitsDecompressionBomb() throws Exception {
        // Highly compressible input: a few KiB of compressed data that inflates to 4 MiB.
        byte[] compressed = deflate(new byte[4 * 1024 * 1024]);
        assertTrue(compressed.length < 64 * 1024);

        assertMaxAllocationExceeded("ZlibDecoder(int)", new ZlibDecoder(64 * 1024), compressed);
        assertMaxAllocationExceeded(
                "ZlibDecoder(ZlibWrapper, int)", new ZlibDecoder(ZlibWrapper.ZLIB, 64 * 1024), compressed);
    }

    @Test
    public void testMaxAllocationWithDictionary() throws Exception {
        byte[] dictionary = "dictionary-dictionary-dictionary".getBytes("UTF-8");

        byte[] data = copyOf(BYTES_LARGE2, 100);
        assertArrayEquals(data, decodeInChunks(
                new ZlibDecoder(dictionary, 1024), deflate(data, dictionary, false), Integer.MAX_VALUE));

        byte[] compressed = deflate(new byte[65536], dictionary, false);
        assertMaxAllocationExceeded("ZlibDecoder(byte[], int)", new ZlibDecoder(dictionary, 1024), compressed);
    }

    private static void assertMaxAllocationExceeded(String message, ZlibDecoder decoder, byte[] compressed) {
        DecoderEmbedder<ChannelBuffer> embedder = new DecoderEmbedder<ChannelBuffer>(decoder);
        try {
            embedder.offer(ChannelBuffers.wrappedBuffer(compressed));
            fail(message + ": decompressed size > maxAllocation, so should have thrown exception");
        } catch (CodecEmbedderException e) {
            Throwable cause = e.getCause();
            assertTrue(message + ": expected CompressionException but was: " + cause,
                    cause instanceof CompressionException);
            assertTrue(message + ": " + cause.getMessage(),
                    cause.getMessage().startsWith("Decompression buffer has reached maximum size"));
        }
        assertTrue(message, decoder.isClosed());
        assertFalse(message, embedder.finish());
    }

    private static byte[] decodeInChunks(ZlibDecoder decoder, byte[] compressed, int chunkSize) {
        DecoderEmbedder<ChannelBuffer> embedder = new DecoderEmbedder<ChannelBuffer>(decoder);
        ChannelBuffer all = ChannelBuffers.dynamicBuffer();
        for (int offset = 0; offset < compressed.length; offset += chunkSize) {
            int length = Math.min(chunkSize, compressed.length - offset);
            embedder.offer(ChannelBuffers.wrappedBuffer(compressed, offset, length));
            drain(embedder, all);
        }
        embedder.finish();
        drain(embedder, all);

        byte[] bytes = new byte[all.readableBytes()];
        all.readBytes(bytes);
        return bytes;
    }

    private static void drain(DecoderEmbedder<ChannelBuffer> embedder, ChannelBuffer all) {
        for (;;) {
            ChannelBuffer buf = embedder.poll();
            if (buf == null) {
                break;
            }
            all.writeBytes(buf);
        }
    }

    private static byte[] compress(ZlibWrapper wrapper, byte[] data) throws IOException {
        switch (wrapper) {
        case ZLIB:
        case ZLIB_OR_NONE:
            return deflate(data);
        case GZIP:
            return gzip(data);
        case NONE:
            return deflate(data, null, true);
        default:
            throw new Error();
        }
    }

    private static byte[] copyOf(byte[] bytes, int length) {
        byte[] copy = new byte[length];
        System.arraycopy(bytes, 0, copy, 0, length);
        return copy;
    }

    private static byte[] gzip(byte[] bytes) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        GZIPOutputStream stream = new GZIPOutputStream(out);
        stream.write(bytes);
        stream.close();
        return out.toByteArray();
    }

    private static byte[] deflate(byte[] bytes, byte[] dictionary, boolean nowrap) throws IOException {
        Deflater deflater = new Deflater(Deflater.DEFAULT_COMPRESSION, nowrap);
        try {
            if (dictionary != null) {
                deflater.setDictionary(dictionary);
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            DeflaterOutputStream stream = new DeflaterOutputStream(out, deflater);
            stream.write(bytes);
            stream.close();
            return out.toByteArray();
        } finally {
            deflater.end();
        }
    }

    private static byte[] deflate(byte[] bytes) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        DeflaterOutputStream stream = new DeflaterOutputStream(out, new Deflater());
        stream.write(bytes);
        stream.close();
        return out.toByteArray();
    }
}
