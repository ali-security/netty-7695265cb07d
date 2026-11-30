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

import org.jboss.netty.handler.codec.http.HttpMethod;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.fail;

/**
 * Tests for {@link RtspMethods#valueOf(String)}, including the method-token smuggling fix
 * for CVE-2026-93565: control bytes around a standard method name must not be stripped and
 * mapped onto the cached constant.
 */
public class RtspMethodsTest {

    @Test
    public void valueOfReturnsCachedInstance() {
        assertSame(RtspMethods.PLAY, RtspMethods.valueOf("PLAY"));
        assertSame(RtspMethods.SETUP, RtspMethods.valueOf("setup"));
        assertSame(RtspMethods.TEARDOWN, RtspMethods.valueOf("TearDown"));
        assertSame(RtspMethods.OPTIONS, RtspMethods.valueOf("OPTIONS"));
    }

    @Test
    public void valueOfReturnsNewInstanceForUnknownMethod() {
        HttpMethod method = RtspMethods.valueOf("custom");
        assertEquals("CUSTOM", method.getName());
    }

    @Test(expected = IllegalArgumentException.class)
    public void valueOfRejectsEmptyName() {
        RtspMethods.valueOf("");
    }

    @Test(expected = NullPointerException.class)
    public void valueOfRejectsNullName() {
        RtspMethods.valueOf(null);
    }

    @Test(expected = IllegalArgumentException.class)
    public void valueOfRejectsNulPaddedCachedMethodName() {
        RtspMethods.valueOf("\u0000PLAY");
    }

    @Test(expected = IllegalArgumentException.class)
    public void valueOfRejectsNulPaddedCachedMethodNameTrailing() {
        RtspMethods.valueOf("SETUP\u0000");
    }

    @Test(expected = IllegalArgumentException.class)
    public void valueOfRejectsCarriageReturnPaddedCachedMethodName() {
        RtspMethods.valueOf("\rTEARDOWN");
    }

    @Test
    public void valueOfDoesNotReturnCachedConstantForControlBytePaddedName() {
        try {
            HttpMethod result = RtspMethods.valueOf("\u0000PLAY");
            assertNotSame(RtspMethods.PLAY, result);
        } catch (IllegalArgumentException expected) {
            // Correct outcome.
        }
    }

    @Test
    public void valueOfRejectsEveryControlOrWhitespacePaddedCachedMethodName() {
        for (char c = 0; c <= 0x20; c ++) {
            assertRejected(c + "PLAY");
            assertRejected("PLAY" + c);
        }
        assertRejected("\u007fPLAY");
        assertRejected("PLAY\u007f");
        assertRejected("PL\u0000AY");
    }

    private static void assertRejected(String name) {
        try {
            HttpMethod result = RtspMethods.valueOf(name);
            fail("Expected IllegalArgumentException for " + escape(name) +
                    " but got " + escape(result.getName()));
        } catch (IllegalArgumentException expected) {
            // Correct outcome.
        }
    }

    private static String escape(String s) {
        StringBuilder buf = new StringBuilder();
        for (int i = 0; i < s.length(); i ++) {
            char c = s.charAt(i);
            if (c < 0x20 || c == 0x7f) {
                buf.append("\\u00").append(Integer.toHexString(0x100 | c).substring(1));
            } else {
                buf.append(c);
            }
        }
        return '"' + buf.toString() + '"';
    }
}
