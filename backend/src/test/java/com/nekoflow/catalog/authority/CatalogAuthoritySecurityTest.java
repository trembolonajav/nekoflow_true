package com.nekoflow.catalog.authority;

import static org.mockito.BDDMockito.given;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.nekoflow.auth.NekoPrincipal;
import com.nekoflow.auth.Role;
import com.nekoflow.auth.SecurityConfig;
import com.nekoflow.auth.UserAccount;
import com.nekoflow.auth.UserRepository;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@WebMvcTest(CatalogAuthorityController.class)
@Import(SecurityConfig.class)
class CatalogAuthoritySecurityTest {
    @Autowired MockMvc mvc;
    @MockBean CatalogAuthorityService authority;
    @MockBean UserRepository users;

    @BeforeEach
    void setUp() {
        for (Role role : Role.values()) {
            long id = role.ordinal() + 1;
            given(users.findById(id)).willReturn(Optional.of(new UserAccount(
                    id, role.name().toLowerCase(), role + "@x.local", role.name(), "x",
                    role, OffsetDateTime.now())));
        }
        given(authority.locks("", "")).willReturn(List.of());
    }

    @Test
    void lockEndpointsRequireEditorRoleAndCsrfForWrites() throws Exception {
        mvc.perform(get("/api/admin/catalog/authority/locks"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/catalog/authority/locks").with(as(Role.MODERATOR)))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/catalog/authority/locks").with(as(Role.EDITOR)))
                .andExpect(status().isOk());
        mvc.perform(put("/api/admin/catalog/authority/locks/WORK/1/title")
                        .with(as(Role.EDITOR)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"editorial\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(put("/api/admin/catalog/authority/locks/WORK/1/title")
                        .with(as(Role.USER)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"editorial\"}"))
                .andExpect(status().isForbidden());
    }

    private static RequestPostProcessor as(Role role) {
        NekoPrincipal principal = new NekoPrincipal(role.ordinal() + 1, role.name(), "x", role);
        return authentication(new UsernamePasswordAuthenticationToken(
                principal, null, principal.getAuthorities()));
    }
}
