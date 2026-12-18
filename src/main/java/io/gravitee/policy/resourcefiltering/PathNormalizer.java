/*
 * Copyright © 2015 The Gravitee team (http://gravitee.io)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.gravitee.policy.resourcefiltering;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Normalizes URL paths to prevent bypass via encoding tricks.
 */
public final class PathNormalizer {

    private static final Pattern PATH_PARAMETERS = Pattern.compile(";[^/]*");
    private static final Pattern PATH_PARAMETERS_DELIMITER = Pattern.compile(";|%3[Bb]");

    private PathNormalizer() {}

    /**
     * Normalize a URL path, preserving encoded slashes ({@code %2F}/{@code %2f}) as literal
     * characters. Equivalent to {@link #normalize(String, boolean)} with {@code decodeEncodedSlash=false}.
     */
    public static String normalize(String path) {
        return normalize(path, false);
    }

    /**
     * Normalize a URL path:
     * <ul>
     *   <li>URL-decode percent-encoded characters (%6e → n)</li>
     *   <li>Collapse multiple slashes (// → /)</li>
     *   <li>Remove dot segments (/./ and /../) per RFC 3986 §5.2.4</li>
     * </ul>
     *
     * @param path the request path to normalize
     * @param decodeEncodedSlash when {@code true}, encoded slashes ({@code %2F}/{@code %2f}) are
     *                           decoded to {@code /} and then collapsed and resolved like any
     *                           other slash. When {@code false}, they are preserved as literal
     *                           {@code %2F}/{@code %2f} in the output so that legitimate uses
     *                           (e.g. identifiers containing a slash) are not altered.
     */
    public static String normalize(String path, boolean decodeEncodedSlash) {
        if (path == null || path.isEmpty()) {
            return path;
        }

        return collapseAndResolve(decode(path, decodeEncodedSlash));
    }

    /**
     * Same as {@link #normalize(String, boolean)}, without the parameters of the path segments. The
     * result depends on whether they are removed before decoding (a servlet container), after decoding
     * or after normalization (a proxy doing it in front of the container), or both before and after
     * decoding, so every one of these paths is returned.
     */
    public static List<String> normalizeWithoutPathParameters(String path, boolean decodeEncodedSlash) {
        if (path == null || path.isEmpty()) {
            return List.of();
        }
        if (!PATH_PARAMETERS_DELIMITER.matcher(path).find()) {
            return List.of(normalize(path, decodeEncodedSlash));
        }

        final String removedBeforeDecoding = decode(removePathParameters(path), decodeEncodedSlash);
        final String removedAfterDecoding = removePathParameters(decode(path, decodeEncodedSlash));
        final String removedBeforeAndAfterDecoding = removePathParameters(removedBeforeDecoding);
        final String removedAfterNormalization = removePathParameters(normalize(path, decodeEncodedSlash));

        return Stream.of(removedBeforeDecoding, removedAfterDecoding, removedBeforeAndAfterDecoding, removedAfterNormalization)
            .map(PathNormalizer::collapseAndResolve)
            .distinct()
            .toList();
    }

    /**
     * Remove the parameters of every path segment (/a;x=1/b;y → /a/b), see RFC 3986 §3.3.
     */
    public static String removePathParameters(String path) {
        return path == null ? null : PATH_PARAMETERS.matcher(path).replaceAll("");
    }

    /**
     * Without decoding the path, remove the parameters of its segments, then resolve the dot segments
     * they were hiding (/a/..;x/b → /b). Both paths are returned, or none when there is no parameter to
     * remove: resolving the other paths is up to {@link #normalize(String, boolean)}.
     */
    public static List<String> resolveWithoutPathParameters(String path) {
        if (path == null || path.indexOf(';') < 0) {
            return List.of();
        }

        final String withoutPathParameters = removePathParameters(path);
        return Stream.of(withoutPathParameters, collapseAndResolve(withoutPathParameters)).distinct().toList();
    }

    private static String decode(String path, boolean decodeEncodedSlash) {
        return URLDecoder.decode(decodeEncodedSlash ? path : protectEncodedSlashes(path), StandardCharsets.UTF_8);
    }

    private static String collapseAndResolve(String path) {
        return removeDotSegments(path.replaceAll("/+", "/"));
    }

    /**
     * Double-encode {@code %2F}/{@code %2f} to {@code %252F}/{@code %252f} so that a subsequent
     * {@link URLDecoder#decode} call produces the literal characters {@code %2F}/{@code %2f}
     * instead of {@code /}.
     */
    private static String protectEncodedSlashes(String path) {
        return path.replace("%2F", "%252F").replace("%2f", "%252f");
    }

    /**
     * Remove dot segments from a path per RFC 3986 §5.2.4.
     */
    private static String removeDotSegments(String path) {
        StringBuilder output = new StringBuilder();
        int i = 0;
        while (i < path.length()) {
            if (path.startsWith("../", i)) {
                i += 3;
            } else if (path.startsWith("./", i)) {
                i += 2;
            } else if (path.startsWith("/./", i)) {
                i += 2;
            } else if (i + 2 == path.length() && path.startsWith("/.", i)) {
                output.append('/');
                i += 2;
            } else if (path.startsWith("/../", i)) {
                i += 3;
                removeLastSegment(output);
            } else if (i + 3 == path.length() && path.startsWith("/..", i)) {
                removeLastSegment(output);
                output.append('/');
                i += 3;
            } else if ((i == path.length() - 1 && path.charAt(i) == '.') || (i == path.length() - 2 && path.startsWith("..", i))) {
                break;
            } else {
                int segStart = i;
                if (path.charAt(i) == '/') {
                    i++;
                }
                int nextSlash = path.indexOf('/', i);
                if (nextSlash == -1) {
                    nextSlash = path.length();
                }
                output.append(path, segStart, nextSlash);
                i = nextSlash;
            }
        }

        return output.length() == 0 ? "/" : output.toString();
    }

    private static void removeLastSegment(StringBuilder output) {
        int lastSlash = output.lastIndexOf("/");
        if (lastSlash >= 0) {
            output.setLength(lastSlash);
        }
    }
}
