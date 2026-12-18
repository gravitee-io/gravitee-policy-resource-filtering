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
package io.gravitee.policy.v3.resourcefiltering;

import io.gravitee.common.http.HttpMethod;
import io.gravitee.common.http.HttpStatusCode;
import io.gravitee.common.util.Maps;
import io.gravitee.gateway.api.Request;
import io.gravitee.gateway.api.Response;
import io.gravitee.policy.api.PolicyChain;
import io.gravitee.policy.api.PolicyResult;
import io.gravitee.policy.api.annotations.OnRequest;
import io.gravitee.policy.resourcefiltering.PathNormalizer;
import io.gravitee.policy.resourcefiltering.configuration.Resource;
import io.gravitee.policy.resourcefiltering.configuration.ResourceFilteringPolicyConfiguration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.util.AntPathMatcher;
import org.springframework.util.PathMatcher;

/**
 * @author David BRASSELY (david.brassely at graviteesource.com)
 * @author Nicolas GERAUD (nicolas.geraud at graviteesource.com)
 * @author GraviteeSource Team
 */
public class ResourceFilteringPolicyV3 {

    protected static final String RESOURCE_FILTERING_FORBIDDEN = "RESOURCE_FILTERING_FORBIDDEN";
    protected static final String RESOURCE_FILTERING_METHOD_NOT_ALLOWED = "RESOURCE_FILTERING_METHOD_NOT_ALLOWED";

    protected enum Rejection {
        FORBIDDEN(RESOURCE_FILTERING_FORBIDDEN, HttpStatusCode.FORBIDDEN_403, "You're not allowed to access this resource"),
        METHOD_NOT_ALLOWED(
            RESOURCE_FILTERING_METHOD_NOT_ALLOWED,
            HttpStatusCode.METHOD_NOT_ALLOWED_405,
            "Method not allowed while accessing this resource"
        );

        private final String key;
        private final int statusCode;
        private final String message;

        Rejection(String key, int statusCode, String message) {
            this.key = key;
            this.statusCode = statusCode;
            this.message = message;
        }

        public String key() {
            return key;
        }

        public int statusCode() {
            return statusCode;
        }

        public String message() {
            return message;
        }
    }

    protected final ResourceFilteringPolicyConfiguration configuration;
    private final PathMatcher pathMatcher = new AntPathMatcher();

    public ResourceFilteringPolicyV3(ResourceFilteringPolicyConfiguration configuration) {
        this.configuration = configuration;
    }

    @OnRequest
    public void onRequest(Request request, Response response, PolicyChain policyChain) {
        evaluate(request.contextPath(), request.method(), request.path()).ifPresentOrElse(
            rejection ->
                policyChain.failWith(
                    PolicyResult.failure(
                        rejection.key(),
                        rejection.statusCode(),
                        rejection.message(),
                        Maps.<String, Object>builder().put("path", request.path()).put("method", request.method()).build()
                    )
                ),
            () -> policyChain.doNext(request, response)
        );
    }

    /**
     * Evaluate the request path against the whitelist and the blacklist, both with and without its
     * path parameters: the request is rejected as soon as one of these paths is.
     */
    protected Optional<Rejection> evaluate(String contextPath, HttpMethod method, String requestPath) {
        final List<Resource> whitelist = configuration.getWhitelist();
        final List<Resource> blacklist = configuration.getBlacklist();
        final String path = configuration.isNormalizeRequestPath()
            ? PathNormalizer.normalize(requestPath, configuration.isDecodeEncodedSlash())
            : requestPath;

        final Optional<Rejection> rejection = evaluate(contextPath, method, whitelist, blacklist, path);
        if (rejection.isPresent()) {
            return rejection;
        }

        final List<String> pathsWithoutParameters = withoutPathParameters(requestPath)
            .stream()
            .filter(pathWithoutParameters -> !pathWithoutParameters.equals(path))
            .toList();
        if (pathsWithoutParameters.isEmpty()) {
            return Optional.empty();
        }

        final List<Resource> completedWhitelist = completeWhitelist(whitelist);
        return pathsWithoutParameters
            .stream()
            .flatMap(pathWithoutParameters -> evaluate(contextPath, method, completedWhitelist, blacklist, pathWithoutParameters).stream())
            .findFirst();
    }

    private List<String> withoutPathParameters(String requestPath) {
        return configuration.isNormalizeRequestPath()
            ? PathNormalizer.normalizeWithoutPathParameters(requestPath, configuration.isDecodeEncodedSlash())
            : PathNormalizer.resolveWithoutPathParameters(requestPath);
    }

    private Optional<Rejection> evaluate(
        String contextPath,
        HttpMethod method,
        List<Resource> whitelist,
        List<Resource> blacklist,
        String path
    ) {
        if (!match(true, contextPath, whitelist, method, pathMatcher, path)) {
            return Optional.of(
                methodMismatch(true, contextPath, whitelist, method, pathMatcher, path) ? Rejection.METHOD_NOT_ALLOWED : Rejection.FORBIDDEN
            );
        }
        if (match(false, contextPath, blacklist, method, pathMatcher, path)) {
            return Optional.of(
                methodMismatch(false, contextPath, blacklist, method, pathMatcher, path)
                    ? Rejection.METHOD_NOT_ALLOWED
                    : Rejection.FORBIDDEN
            );
        }
        return Optional.empty();
    }

    /**
     * Complete the whitelist so that a rule written with path parameters (/products;*) still allows the
     * path it targets once the parameters are removed from that path.
     */
    private static List<Resource> completeWhitelist(List<Resource> whitelist) {
        if (whitelist == null) {
            return List.of();
        }
        final List<Resource> resources = new ArrayList<>(whitelist);
        for (Resource resource : whitelist) {
            if (resource.getPattern() != null && resource.getPattern().contains(";")) {
                final Resource withoutPathParameters = new Resource();
                withoutPathParameters.setPattern(PathNormalizer.removePathParameters(resource.getPattern()));
                withoutPathParameters.setMethods(resource.getMethods());
                resources.add(withoutPathParameters);
            }
        }
        return resources;
    }

    protected static boolean match(
        boolean whitelist,
        String contextPath,
        List<Resource> resources,
        HttpMethod method,
        PathMatcher pathMatcher,
        String path
    ) {
        if (resources == null || resources.isEmpty()) {
            return whitelist;
        }

        for (Resource resource : resources) {
            if (
                (resource.getMethods() == null || resource.getMethods().isEmpty() || resource.getMethods().contains(method)) &&
                (resource.getPattern() == null ||
                    pathMatcher.match(resource.getPattern(), path) ||
                    pathMatcher.match(contextPath + resource.getPattern(), path))
            ) {
                return true;
            }
        }

        return false;
    }

    protected static boolean methodMismatch(
        boolean whitelist,
        String contextPath,
        List<Resource> resources,
        HttpMethod method,
        PathMatcher pathMatcher,
        String path
    ) {
        if (!(resources == null || resources.isEmpty())) {
            for (Resource resource : resources) {
                boolean pathMatch = (resource.getPattern() == null ||
                    pathMatcher.match(resource.getPattern(), path) ||
                    pathMatcher.match(contextPath + resource.getPattern(), path));

                if (whitelist && pathMatch && (resource.getMethods() != null && !resource.getMethods().contains(method))) {
                    return true;
                }

                if (!whitelist && pathMatch && (resource.getMethods() != null && resource.getMethods().contains(method))) {
                    return true;
                }
            }
        }

        return false;
    }
}
