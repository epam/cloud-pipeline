/*
 * Copyright 2026 EPAM Systems, Inc. (https://www.epam.com/)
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

package com.epam.pipeline.manager.security;

import com.epam.pipeline.entity.user.DefaultRoles;
import com.epam.pipeline.security.UserContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.User;

import java.util.Collections;

import static org.assertj.core.api.Assertions.assertThat;

public class AuthManagerHasRoleTest {

    private static final String NAME = "user";

    private final AuthManager authManager = new AuthManager();

    @AfterEach
    public void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    public void shouldFindRoleOfUserContext() {
        final UserContext context = new UserContext(1L, NAME);
        context.setRoles(Collections.singletonList(DefaultRoles.ROLE_SETTINGS_READER.getRole()));
        authenticate(context);

        assertThat(authManager.hasRole(DefaultRoles.ROLE_SETTINGS_READER)).isTrue();
        assertThat(authManager.isAdmin()).isFalse();
    }

    @Test
    public void shouldFindAuthorityOfUser() {
        authenticate(new User(NAME, "", Collections.singletonList(
                new SimpleGrantedAuthority(DefaultRoles.ROLE_ADMIN.getName()))));

        assertThat(authManager.isAdmin()).isTrue();
        assertThat(authManager.hasRole(DefaultRoles.ROLE_SETTINGS_READER)).isFalse();
    }

    @Test
    public void shouldFindNoRoleWithoutAuthentication() {
        assertThat(authManager.hasRole(DefaultRoles.ROLE_SETTINGS_READER)).isFalse();
    }

    private void authenticate(final Object principal) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, Collections.emptyList()));
    }
}
