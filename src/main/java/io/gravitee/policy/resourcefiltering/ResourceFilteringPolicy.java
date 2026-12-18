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

import io.gravitee.gateway.reactive.api.ExecutionFailure;
import io.gravitee.gateway.reactive.api.context.http.HttpPlainExecutionContext;
import io.gravitee.gateway.reactive.api.policy.http.HttpPolicy;
import io.gravitee.policy.resourcefiltering.configuration.ResourceFilteringPolicyConfiguration;
import io.gravitee.policy.v3.resourcefiltering.ResourceFilteringPolicyV3;
import io.reactivex.rxjava3.core.Completable;

/**
 * @author David BRASSELY (david.brassely at graviteesource.com)
 * @author Nicolas GERAUD (nicolas.geraud at graviteesource.com)
 * @author GraviteeSource Team
 */
public class ResourceFilteringPolicy extends ResourceFilteringPolicyV3 implements HttpPolicy {

    public ResourceFilteringPolicy(ResourceFilteringPolicyConfiguration configuration) {
        super(configuration);
    }

    @Override
    public String id() {
        return "resource-filtering";
    }

    @Override
    public Completable onRequest(HttpPlainExecutionContext ctx) {
        return Completable.defer(() ->
            evaluate(ctx.request().contextPath(), ctx.request().method(), ctx.request().path())
                .map(rejection ->
                    ctx.interruptWith(new ExecutionFailure(rejection.statusCode()).key(rejection.key()).message(rejection.message()))
                )
                .orElseGet(Completable::complete)
        );
    }
}
