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

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.gravitee.common.http.HttpMethod;
import io.gravitee.common.http.HttpStatusCode;
import io.gravitee.gateway.reactive.api.context.http.HttpPlainExecutionContext;
import io.gravitee.gateway.reactive.api.context.http.HttpPlainRequest;
import io.gravitee.policy.resourcefiltering.configuration.Resource;
import io.gravitee.policy.resourcefiltering.configuration.ResourceFilteringPolicyConfiguration;
import io.reactivex.rxjava3.core.Completable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ResourceFilteringPolicyV4Test {

    @Mock
    private ResourceFilteringPolicyConfiguration configuration;

    @Mock
    private HttpPlainExecutionContext ctx;

    @Mock
    private HttpPlainRequest request;

    private ResourceFilteringPolicy policy;

    @BeforeEach
    void setUp() {
        org.mockito.Mockito.lenient()
            .when(ctx.withLogger(org.mockito.ArgumentMatchers.any()))
            .thenReturn(org.slf4j.LoggerFactory.getLogger(getClass()));
        policy = new ResourceFilteringPolicy(configuration);
        lenient().when(ctx.request()).thenReturn(request);
        lenient().when(ctx.interruptWith(any())).thenReturn(Completable.error(new InterruptedException()));
    }

    // --- No filtering ---

    @Test
    void should_continue_when_no_filtering() {
        when(configuration.getWhitelist()).thenReturn(null);
        when(configuration.getBlacklist()).thenReturn(null);
        when(request.path()).thenReturn("/path");

        policy.onRequest(ctx).test().assertComplete();
    }

    @Test
    void should_continue_when_empty_filtering() {
        when(configuration.getWhitelist()).thenReturn(new ArrayList<>());
        when(configuration.getBlacklist()).thenReturn(new ArrayList<>());
        when(request.path()).thenReturn("/path");

        policy.onRequest(ctx).test().assertComplete();
    }

    // --- Whitelist ---

    @Test
    void should_allow_when_path_matches_whitelist() {
        Resource resource = new Resource();
        resource.setPattern("/**");

        when(configuration.getWhitelist()).thenReturn(Collections.singletonList(resource));
        when(request.path()).thenReturn("/products/123");
        when(request.contextPath()).thenReturn("/products/123/");

        policy.onRequest(ctx).test().assertComplete();
    }

    @Test
    void should_deny_when_path_does_not_match_whitelist() {
        Resource resource = new Resource();
        resource.setPattern("/allowed/**");

        when(configuration.getWhitelist()).thenReturn(Collections.singletonList(resource));
        when(request.path()).thenReturn("/forbidden/data");
        when(request.contextPath()).thenReturn("/");

        policy.onRequest(ctx).test().assertError(InterruptedException.class);

        verify(ctx).interruptWith(argThat(failure -> failure.statusCode() == HttpStatusCode.FORBIDDEN_403));
    }

    @Test
    void should_deny_with_405_when_method_mismatch_on_whitelist() {
        Resource resource = new Resource();
        resource.setPattern("/**");
        resource.setMethods(Collections.singletonList(HttpMethod.GET));

        when(configuration.getWhitelist()).thenReturn(Collections.singletonList(resource));
        when(request.path()).thenReturn("/products/123");
        when(request.contextPath()).thenReturn("/products/123/");
        when(request.method()).thenReturn(HttpMethod.POST);

        policy.onRequest(ctx).test().assertError(InterruptedException.class);

        verify(ctx).interruptWith(argThat(failure -> failure.statusCode() == HttpStatusCode.METHOD_NOT_ALLOWED_405));
    }

    @Test
    void should_allow_when_method_matches_whitelist() {
        Resource resource = new Resource();
        resource.setPattern("/**");
        resource.setMethods(Collections.singletonList(HttpMethod.GET));

        when(configuration.getWhitelist()).thenReturn(Collections.singletonList(resource));
        when(request.path()).thenReturn("/products/123");
        when(request.contextPath()).thenReturn("/products/123/");
        when(request.method()).thenReturn(HttpMethod.GET);

        policy.onRequest(ctx).test().assertComplete();
    }

    // --- Blacklist ---

    @Test
    void should_deny_when_path_matches_blacklist() {
        Resource resource = new Resource();
        resource.setPattern("/admin/**");

        when(configuration.getBlacklist()).thenReturn(Collections.singletonList(resource));
        when(request.path()).thenReturn("/admin/secret");
        when(request.contextPath()).thenReturn("/");

        policy.onRequest(ctx).test().assertError(InterruptedException.class);

        verify(ctx).interruptWith(argThat(failure -> failure.statusCode() == HttpStatusCode.FORBIDDEN_403));
    }

    @Test
    void should_allow_when_path_does_not_match_blacklist() {
        Resource resource = new Resource();
        resource.setPattern("/admin/**");

        when(configuration.getBlacklist()).thenReturn(Collections.singletonList(resource));
        when(request.path()).thenReturn("/public/data");
        when(request.contextPath()).thenReturn("/");

        policy.onRequest(ctx).test().assertComplete();
    }

    @Test
    void should_deny_with_405_when_method_matches_blacklist() {
        Resource resource = new Resource();
        resource.setPattern("/**");
        resource.setMethods(Collections.singletonList(HttpMethod.DELETE));

        when(configuration.getBlacklist()).thenReturn(Collections.singletonList(resource));
        when(request.path()).thenReturn("/products/123");
        when(request.contextPath()).thenReturn("/");
        when(request.method()).thenReturn(HttpMethod.DELETE);

        policy.onRequest(ctx).test().assertError(InterruptedException.class);

        verify(ctx).interruptWith(argThat(failure -> failure.statusCode() == HttpStatusCode.METHOD_NOT_ALLOWED_405));
    }

    @Test
    void should_allow_when_method_does_not_match_blacklist() {
        Resource resource = new Resource();
        resource.setPattern("/**");
        resource.setMethods(Collections.singletonList(HttpMethod.GET));

        when(configuration.getBlacklist()).thenReturn(Collections.singletonList(resource));
        when(request.path()).thenReturn("/products/123");
        when(request.contextPath()).thenReturn("/");
        when(request.method()).thenReturn(HttpMethod.POST);

        policy.onRequest(ctx).test().assertComplete();
    }

    // --- Ant patterns with context path ---

    @Test
    void should_deny_with_context_path_pattern() {
        Resource resource = new Resource();
        resource.setPattern("/**/prices");

        when(configuration.getBlacklist()).thenReturn(Collections.singletonList(resource));
        when(request.path()).thenReturn("/products/123/store/prices");
        when(request.contextPath()).thenReturn("/products/");

        policy.onRequest(ctx).test().assertError(InterruptedException.class);

        verify(ctx).interruptWith(argThat(failure -> failure.statusCode() == HttpStatusCode.FORBIDDEN_403));
    }

    @Test
    void should_allow_with_context_path_single_level_wildcard() {
        Resource resource = new Resource();
        resource.setPattern("/*");

        when(configuration.getWhitelist()).thenReturn(Collections.singletonList(resource));
        when(request.path()).thenReturn("/products/123");
        when(request.contextPath()).thenReturn("/products/");

        policy.onRequest(ctx).test().assertComplete();
    }

    @Test
    void should_allow_whitelist_with_multiple_resources_first_matches() {
        Resource resource1 = new Resource();
        resource1.setPattern("/**/prices/*");
        Resource resource2 = new Resource();
        resource2.setPattern("/**/media/*");

        when(configuration.getWhitelist()).thenReturn(Arrays.asList(resource1, resource2));
        when(request.path()).thenReturn("/products/123/store/prices/toto");
        when(request.contextPath()).thenReturn("/products/");

        policy.onRequest(ctx).test().assertComplete();
    }

    @Test
    void should_allow_whitelist_with_multiple_resources_second_matches() {
        Resource resource1 = new Resource();
        resource1.setPattern("/**/prices/*");
        Resource resource2 = new Resource();
        resource2.setPattern("/**/media/*");

        when(configuration.getWhitelist()).thenReturn(Arrays.asList(resource2, resource1));
        when(request.path()).thenReturn("/products/123/store/prices/toto");
        when(request.contextPath()).thenReturn("/products/");

        policy.onRequest(ctx).test().assertComplete();
    }

    // --- Path normalization tests ---

    @Test
    void should_block_blacklisted_path_with_url_encoding() {
        Resource resource = new Resource();
        resource.setPattern("/admin/**");

        when(configuration.getBlacklist()).thenReturn(Collections.singletonList(resource));
        when(configuration.isNormalizeRequestPath()).thenReturn(true);
        when(request.path()).thenReturn("/admi%6e/test");
        when(request.contextPath()).thenReturn("/");

        policy.onRequest(ctx).test().assertError(InterruptedException.class);

        verify(ctx).interruptWith(argThat(failure -> failure.statusCode() == HttpStatusCode.FORBIDDEN_403));
    }

    @Test
    void should_block_blacklisted_path_with_double_slash() {
        Resource resource = new Resource();
        resource.setPattern("/admin/**");

        when(configuration.getBlacklist()).thenReturn(Collections.singletonList(resource));
        when(configuration.isNormalizeRequestPath()).thenReturn(true);
        when(request.path()).thenReturn("/admin//test");
        when(request.contextPath()).thenReturn("/");

        policy.onRequest(ctx).test().assertError(InterruptedException.class);

        verify(ctx).interruptWith(argThat(failure -> failure.statusCode() == HttpStatusCode.FORBIDDEN_403));
    }

    @Test
    void should_block_blacklisted_path_with_dot_segment() {
        Resource resource = new Resource();
        resource.setPattern("/admin/**");

        when(configuration.getBlacklist()).thenReturn(Collections.singletonList(resource));
        when(configuration.isNormalizeRequestPath()).thenReturn(true);
        when(request.path()).thenReturn("/admin/./test");
        when(request.contextPath()).thenReturn("/");

        policy.onRequest(ctx).test().assertError(InterruptedException.class);

        verify(ctx).interruptWith(argThat(failure -> failure.statusCode() == HttpStatusCode.FORBIDDEN_403));
    }

    @Test
    void should_block_blacklisted_path_with_parent_traversal() {
        Resource resource = new Resource();
        resource.setPattern("/admin/**");

        when(configuration.getBlacklist()).thenReturn(Collections.singletonList(resource));
        when(configuration.isNormalizeRequestPath()).thenReturn(true);
        when(request.path()).thenReturn("/admin/../admin/test");
        when(request.contextPath()).thenReturn("/");

        policy.onRequest(ctx).test().assertError(InterruptedException.class);

        verify(ctx).interruptWith(argThat(failure -> failure.statusCode() == HttpStatusCode.FORBIDDEN_403));
    }

    @Test
    void should_allow_encoded_whitelist_path_when_normalized() {
        Resource resource = new Resource();
        resource.setPattern("/public/**");

        when(configuration.getWhitelist()).thenReturn(Collections.singletonList(resource));
        when(configuration.isNormalizeRequestPath()).thenReturn(true);
        when(request.path()).thenReturn("/publi%63/data");
        when(request.contextPath()).thenReturn("/");

        policy.onRequest(ctx).test().assertComplete();
    }

    @Test
    void should_not_normalize_when_disabled() {
        Resource resource = new Resource();
        resource.setPattern("/admin/**");

        when(configuration.getBlacklist()).thenReturn(Collections.singletonList(resource));
        when(configuration.isNormalizeRequestPath()).thenReturn(false);
        when(request.path()).thenReturn("/admi%6e/test");
        when(request.contextPath()).thenReturn("/");

        policy.onRequest(ctx).test().assertComplete();
    }

    // --- Path parameters tests ---

    @ParameterizedTest
    @ValueSource(
        strings = {
            "/admin;x/users",
            "/admin;/users",
            "/admin;a=1;b=2/users",
            "/admin;a%2Fb/users",
            "/;x/admin/users",
            "/admin/;x/users",
            "/admin/users;x",
            "/admin;x/users;y",
            "/public/..;/admin/users",
            "/public/..;x=1/admin/users",
        }
    )
    void should_reject_blacklisted_path_with_path_parameters(String path) {
        when(configuration.getBlacklist()).thenReturn(resources("/admin/users"));
        when(request.path()).thenReturn(path);
        when(request.contextPath()).thenReturn("/");

        policy.onRequest(ctx).test().assertError(InterruptedException.class);

        verify(ctx).interruptWith(argThat(failure -> failure.statusCode() == HttpStatusCode.FORBIDDEN_403));
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "/admin;x/users",
            "/admi%6e;x/users",
            "/admin%3Bx/users",
            "/public/..;/admin/users",
            "/public/..;x=1/admin/users",
            "/public/%2e%2e;x/admin/users",
            "/public/a/..;/../admin/users",
            "/public/a/..%3B/../admin/users",
            "/admin;a/..%3B/../users",
            "/admin;a/.%3B/../users",
            "/admin;a/;b/../users",
            "/admin/.;x/users",
        }
    )
    void should_reject_blacklisted_path_with_path_parameters_when_normalized(String path) {
        when(configuration.getBlacklist()).thenReturn(resources("/admin/users"));
        when(configuration.isNormalizeRequestPath()).thenReturn(true);
        when(request.path()).thenReturn(path);
        when(request.contextPath()).thenReturn("/");

        policy.onRequest(ctx).test().assertError(InterruptedException.class);

        verify(ctx).interruptWith(argThat(failure -> failure.statusCode() == HttpStatusCode.FORBIDDEN_403));
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "/admin;x/users",
            "/admin;a%2Fb/users",
            "/admin%2Fusers;x",
            "/public/..;a%2Fb/admin/users",
            "/admin;a/..%3B/../users",
            "/;%2Fadmin/users",
        }
    )
    void should_reject_blacklisted_path_with_path_parameters_when_encoded_slashes_are_decoded(String path) {
        when(configuration.getBlacklist()).thenReturn(resources("/admin/users"));
        when(configuration.isNormalizeRequestPath()).thenReturn(true);
        when(configuration.isDecodeEncodedSlash()).thenReturn(true);
        when(request.path()).thenReturn(path);
        when(request.contextPath()).thenReturn("/");

        policy.onRequest(ctx).test().assertError(InterruptedException.class);

        verify(ctx).interruptWith(argThat(failure -> failure.statusCode() == HttpStatusCode.FORBIDDEN_403));
    }

    @Test
    void should_reject_path_below_blacklisted_one_when_encoded_parameter_delimiter_is_literal() {
        when(configuration.getBlacklist()).thenReturn(resources("/admin/**"));
        when(configuration.isNormalizeRequestPath()).thenReturn(true);
        when(request.path()).thenReturn("/admin;a/..%3B/users");
        when(request.contextPath()).thenReturn("/");

        policy.onRequest(ctx).test().assertError(InterruptedException.class);

        verify(ctx).interruptWith(argThat(failure -> failure.statusCode() == HttpStatusCode.FORBIDDEN_403));
    }

    @Test
    void should_reject_with_405_blacklisted_method_on_path_with_path_parameters() {
        List<Resource> blacklist = resources("/items/*");
        blacklist.getFirst().setMethods(List.of(HttpMethod.DELETE));
        when(configuration.getBlacklist()).thenReturn(blacklist);
        when(request.path()).thenReturn("/items;x/1");
        when(request.contextPath()).thenReturn("/");
        when(request.method()).thenReturn(HttpMethod.DELETE);

        policy.onRequest(ctx).test().assertError(InterruptedException.class);

        verify(ctx).interruptWith(argThat(failure -> failure.statusCode() == HttpStatusCode.METHOD_NOT_ALLOWED_405));
    }

    @Test
    void should_reject_path_leaving_whitelist_once_path_parameters_are_ignored() {
        when(configuration.getWhitelist()).thenReturn(resources("/files/*.json"));
        when(request.path()).thenReturn("/files/secret;.json");
        when(request.contextPath()).thenReturn("/");

        policy.onRequest(ctx).test().assertError(InterruptedException.class);

        verify(ctx).interruptWith(argThat(failure -> failure.statusCode() == HttpStatusCode.FORBIDDEN_403));
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void should_reject_path_leaving_whitelist_through_dot_segment_with_path_parameters(boolean normalizeRequestPath) {
        when(configuration.getWhitelist()).thenReturn(resources("/public/**"));
        when(configuration.isNormalizeRequestPath()).thenReturn(normalizeRequestPath);
        when(request.path()).thenReturn("/public/..;/admin/users");
        when(request.contextPath()).thenReturn("/");

        policy.onRequest(ctx).test().assertError(InterruptedException.class);

        verify(ctx).interruptWith(argThat(failure -> failure.statusCode() == HttpStatusCode.FORBIDDEN_403));
    }

    @ParameterizedTest
    @CsvSource({ "/products,/products;color=red", "/products/**,/products;color=red/1", "/products;*,/products" })
    void should_not_extend_whitelist_to_path_parameters(String pattern, String path) {
        when(configuration.getWhitelist()).thenReturn(resources(pattern));
        when(request.path()).thenReturn(path);
        when(request.contextPath()).thenReturn("/");

        policy.onRequest(ctx).test().assertError(InterruptedException.class);

        verify(ctx).interruptWith(argThat(failure -> failure.statusCode() == HttpStatusCode.FORBIDDEN_403));
    }

    @Test
    void should_still_reject_path_matching_blacklist_pattern_with_path_parameters() {
        when(configuration.getBlacklist()).thenReturn(resources("/**/*;*/**"));
        when(request.path()).thenReturn("/products;color=red/1");
        when(request.contextPath()).thenReturn("/");

        policy.onRequest(ctx).test().assertError(InterruptedException.class);

        verify(ctx).interruptWith(argThat(failure -> failure.statusCode() == HttpStatusCode.FORBIDDEN_403));
    }

    @ParameterizedTest
    @CsvSource(
        {
            "/products/**,/products/1;color=red",
            "/products;*,/products;color=red",
            "/products;*/**,/products;color=red/1",
            "/users/{id:[^;]+}/**,/users/1/orders;v=1",
            "/files/a%20b/**,/files/a%20b/1;v=1",
        }
    )
    void should_allow_whitelisted_path_with_path_parameters(String pattern, String path) {
        when(configuration.getWhitelist()).thenReturn(resources(pattern));
        when(request.path()).thenReturn(path);
        when(request.contextPath()).thenReturn("/");

        policy.onRequest(ctx).test().assertComplete();
    }

    @Test
    void should_allow_path_with_path_parameters_outside_of_blacklist() {
        when(configuration.getBlacklist()).thenReturn(resources("/admin/**"));
        when(request.path()).thenReturn("/products;color=red/1");
        when(request.contextPath()).thenReturn("/");

        policy.onRequest(ctx).test().assertComplete();
    }

    private static List<Resource> resources(String pattern) {
        Resource resource = new Resource();
        resource.setPattern(pattern);
        return List.of(resource);
    }
}
