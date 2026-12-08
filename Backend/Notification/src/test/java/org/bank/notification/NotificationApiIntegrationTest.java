package org.bank.notification;

import com.jayway.jsonpath.JsonPath;
import org.bank.notification.delivery.DeliveryProcessor;
import org.bank.notification.support.TestIdentity;
import org.bank.notification.support.TestUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end checks of the Notification service against a real PostgreSQL (Flyway schema, SKIP LOCKED claim),
 * with requests authenticated by tokens in the format Identity issues and a mocked SMTP sender.
 * Skipped when Docker is unavailable.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class NotificationApiIntegrationTest {

    private static final String BASE = "/api/v1/notifications";
    private static final String TEMPLATES = "/api/v1/notification-templates";

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @DynamicPropertySource
    static void identityPublicKeys(DynamicPropertyRegistry registry) {
        registry.add("bank.security.jwt.jwk-set-uri", TestIdentity.get()::jwkSetUri);
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired DeliveryProcessor processor;
    @MockitoBean JavaMailSender mailSender;

    private final TestIdentity identity = TestIdentity.get();
    private final TestUser admin = TestUser.admin();
    private final TestUser manager = TestUser.manager("BR001");
    private final TestUser teller = TestUser.teller("BR001");
    private final TestUser auditor = TestUser.auditor();
    private final AtomicBoolean mailDown = new AtomicBoolean();

    @BeforeEach
    void mockSmtp() {
        reset(mailSender);
        mailDown.set(false);
        doAnswer(invocation -> {
            if (mailDown.get()) {
                throw new MailSendException("smtp down");
            }
            return null;
        }).when(mailSender).send(any(SimpleMailMessage.class));
    }

    @Nested
    class SecurityAndValidation {

        @Test
        void callersWithoutAValidTokenAreRejected() throws Exception {
            mvc.perform(MockMvcRequestBuilders.get(BASE)).andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
            mvc.perform(MockMvcRequestBuilders.get(BASE)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + identity.forgedTokenFor(admin)))
                    .andExpect(status().isUnauthorized());
        }

        @Test
        void permissionsGateEachOperation() throws Exception {
            send(get(BASE), teller).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
            send(post(BASE), auditor, adHoc(email("x"), "s", "b", null)).andExpect(status().isForbidden());
            send(post(BASE + "/" + UUID.randomUUID() + "/retry"), teller).andExpect(status().isForbidden());
            send(post(TEMPLATES), manager, newTemplate("MGR_TEMPLATE")).andExpect(status().isForbidden());
            send(get(BASE), auditor).andExpect(status().isOk());
            send(get(TEMPLATES), auditor).andExpect(status().isOk());
            send(post(BASE), teller, adHoc(email("teller"), "Hello", "Body", null)).andExpect(status().isCreated());
        }

        @Test
        void invalidRequestsAreRejectedWithFieldViolations() throws Exception {
            send(post(BASE), teller, "{}").andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
            send(post(BASE), teller, "{\"recipient\":\"a@b.com\",\"templateCode\":\"lower-case\"}")
                    .andExpect(status().isUnprocessableContent());
            send(post(BASE), teller, adHoc(email("x"), "s", "b", "bad id with spaces")).andExpect(status().isUnprocessableContent());
            send(get(TEMPLATES + "/not_valid"), auditor).andExpect(status().isUnprocessableContent());
            send(post(TEMPLATES), admin, "{\"code\":\"lower\",\"bodyTemplate\":\"x\"}").andExpect(status().isUnprocessableContent());
        }

        @Test
        void unsupportedSortPropertiesAreRejected() throws Exception {
            send(get(BASE + "?sort=body"), auditor).andExpect(status().isBadRequest());
        }
    }

    @Nested
    class Queueing {

        @Test
        void templateIsRenderedAndTheRecipientIsMasked() throws Exception {
            send(post(BASE), teller, """
                    {"templateCode":"ACCOUNT_STATUS_CHANGED","recipient":"Jane.Doe@Example.com",
                     "params":{"accountNumber":"ACC-1","status":"FROZEN"}}""")
                    .andExpect(status().isCreated())
                    .andExpect(header().string("Location", startsWith("http://localhost/api/v1/notifications/")))
                    .andExpect(jsonPath("$.status").value("PENDING"))
                    .andExpect(jsonPath("$.recipient").value("j***@example.com"))
                    .andExpect(jsonPath("$.subject").value("Your account ACC-1 is now FROZEN"))
                    .andExpect(jsonPath("$.body").value("Dear customer, the status of account ACC-1 changed to FROZEN."));
        }

        @Test
        void repeatingAnExternalIdReturnsTheFirstNotification() throws Exception {
            String externalId = "evt-" + UUID.randomUUID();
            String first = send(post(BASE), teller, adHoc(email("idem"), "Hi", "Body", externalId))
                    .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
            String second = send(post(BASE), teller, adHoc(email("idem"), "Hi", "Body", externalId))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            assertThat((String) JsonPath.read(second, "$.id")).isEqualTo(JsonPath.read(first, "$.id"));
            assertThat(jdbc.queryForObject("select count(*) from notifications where external_id = ?", Integer.class,
                    externalId)).isEqualTo(1);
        }

        @Test
        void concurrentRequestsWithTheSameExternalIdQueueOneNotification() throws Exception {
            String externalId = "evt-" + UUID.randomUUID();
            String body = adHoc(email("race"), "Hi", "Body", externalId);
            var pool = java.util.concurrent.Executors.newFixedThreadPool(4);
            try {
                var start = new java.util.concurrent.CountDownLatch(1);
                var results = new java.util.ArrayList<java.util.concurrent.Future<Integer>>();
                for (int i = 0; i < 4; i++) {
                    results.add(pool.submit(() -> {
                        start.await();
                        return send(post(BASE), teller, body).andReturn().getResponse().getStatus();
                    }));
                }
                start.countDown();
                int created = 0;
                for (var result : results) {
                    int status = result.get(30, java.util.concurrent.TimeUnit.SECONDS);
                    assertThat(status).isIn(200, 201);
                    if (status == 201) {
                        created++;
                    }
                }
                assertThat(created).isEqualTo(1);
            } finally {
                pool.shutdownNow();
            }
            assertThat(jdbc.queryForObject("select count(*) from notifications where external_id = ?", Integer.class,
                    externalId)).isEqualTo(1);
        }

        @Test
        void businessRulesAreEnforced() throws Exception {
            send(post(BASE), teller, "{\"templateCode\":\"NO_SUCH\",\"recipient\":\"a@b.com\"}").andExpect(status().isNotFound());
            send(post(BASE), teller, "{\"templateCode\":\"MFA_CODE\",\"recipient\":\"a@bank.com\",\"params\":{\"code\":\"1\"}}")
                    .andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.message").value("Missing template parameter: minutes"));
            send(post(BASE), teller, adHoc("not-an-email", "s", "b", null)).andExpect(status().isUnprocessableContent());
            send(post(BASE), teller, "{\"recipient\":\"a@bank.com\",\"subject\":\"s\"}").andExpect(status().isUnprocessableContent());
            send(post(BASE), teller, "{\"recipient\":\"a@bank.com\",\"body\":\"b\"}").andExpect(status().isUnprocessableContent());
            send(post(BASE), teller, "{\"channel\":\"SMS\",\"recipient\":\"+20100\",\"body\":\"b\"}")
                    .andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.message").value("Channel SMS is not supported yet"));
        }

        @Test
        void aSubjectCannotCarryLineBreaks() throws Exception {
            send(post(BASE), teller, adHoc(email("hdr"), "Hello\\r\\nBcc: evil@x.com", "Body", null))
                    .andExpect(status().isCreated()).andExpect(jsonPath("$.subject").value("Hello Bcc: evil@x.com"));
        }

        @Test
        void searchFiltersAndPagesNewestFirst() throws Exception {
            String recipient = email("search");
            String id = send(post(BASE), teller, adHoc(recipient, "S", "B", null)).andReturn().getResponse().getContentAsString();
            send(get(BASE + "?recipient=" + recipient.toUpperCase() + "&status=PENDING"), auditor)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalElements").value(1))
                    .andExpect(jsonPath("$.content[0].id").value((String) JsonPath.read(id, "$.id")))
                    .andExpect(jsonPath("$.content[0].body").doesNotExist());
            send(get(BASE + "?size=1000"), auditor).andExpect(status().isOk()).andExpect(jsonPath("$.size").value(100));
        }
    }

    @Nested
    class Delivery {

        @Test
        void aPendingNotificationIsSentAndTheAttemptIsRecorded() throws Exception {
            String id = queue(email("ok"), "Welcome", "Hello there");
            drain();

            send(get(BASE + "/" + id), auditor).andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("SENT"))
                    .andExpect(jsonPath("$.attempts").value(1))
                    .andExpect(jsonPath("$.sentAt").isNotEmpty());
            send(get(BASE + "/" + id + "/attempts"), auditor).andExpect(status().isOk())
                    .andExpect(jsonPath("$.length()").value(1))
                    .andExpect(jsonPath("$[0].status").value("SUCCESS"))
                    .andExpect(jsonPath("$[0].provider").value("smtp"));

            ArgumentCaptor<SimpleMailMessage> mail = ArgumentCaptor.forClass(SimpleMailMessage.class);
            verify(mailSender, atLeastOnce()).send(mail.capture());
            assertThat(mail.getAllValues()).anySatisfy(m -> {
                assertThat(m.getTo()).containsExactly(recipientOf(id));
                assertThat(m.getSubject()).isEqualTo("Welcome");
                assertThat(m.getText()).isEqualTo("Hello there");
                assertThat(m.getFrom()).isEqualTo("no-reply@bank.test");
            });
            assertThat(outboxCount(id, "notification.sent")).isEqualTo(1);
        }

        @Test
        void aOneTimeCodeIsDeliveredButNeverExposedOrKept() throws Exception {
            String id = JsonPath.read(send(post(BASE), teller,
                    "{\"templateCode\":\"MFA_CODE\",\"recipient\":\"" + email("mfa")
                            + "\",\"params\":{\"code\":\"481516\",\"minutes\":\"5\"}}")
                    .andExpect(status().isCreated()).andExpect(jsonPath("$.body").doesNotExist())
                    .andReturn().getResponse().getContentAsString(), "$.id");
            assertThat(jdbc.queryForObject("select body from notifications where id = ?::uuid", String.class, id))
                    .contains("481516");
            drain();

            ArgumentCaptor<SimpleMailMessage> mail = ArgumentCaptor.forClass(SimpleMailMessage.class);
            verify(mailSender, atLeastOnce()).send(mail.capture());
            assertThat(mail.getAllValues()).anySatisfy(m -> assertThat(m.getText()).contains("481516"));
            assertThat(jdbc.queryForObject("select body from notifications where id = ?::uuid", String.class, id)).isNull();
            send(get(BASE + "/" + id), auditor).andExpect(jsonPath("$.status").value("SENT"))
                    .andExpect(jsonPath("$.body").doesNotExist());
        }

        @Test
        void failuresAreRetriedWithBackoffUntilTheAttemptsRunOut() throws Exception {
            mailDown.set(true);
            String id = queue(email("down"), "Hi", "Body");

            drain();
            send(get(BASE + "/" + id), auditor).andExpect(jsonPath("$.status").value("PENDING"))
                    .andExpect(jsonPath("$.attempts").value(1))
                    .andExpect(jsonPath("$.lastError").value("SMTP delivery failed: MailSendException"));
            // Not due yet: another poll must not touch it.
            assertThat(processor.processDueBatch()).isZero();

            makeDue(id);
            drain();
            makeDue(id);
            drain();

            send(get(BASE + "/" + id), auditor).andExpect(jsonPath("$.status").value("FAILED"))
                    .andExpect(jsonPath("$.attempts").value(3));
            send(get(BASE + "/" + id + "/attempts"), auditor).andExpect(jsonPath("$.length()").value(3))
                    .andExpect(jsonPath("$[2].status").value("FAILURE"));
            assertThat(outboxCount(id, "notification.failed")).isEqualTo(1);
        }

        @Test
        void aFailedNotificationCanBeRetriedByAnOperator() throws Exception {
            mailDown.set(true);
            String id = queue(email("retry"), "Hi", "Body");
            for (int i = 0; i < 3; i++) {
                drain();
                makeDue(id);
            }
            send(get(BASE + "/" + id), auditor).andExpect(jsonPath("$.status").value("FAILED"));

            send(post(BASE + "/" + id + "/retry"), teller).andExpect(status().isForbidden());
            mailDown.set(false);
            send(post(BASE + "/" + id + "/retry"), manager).andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("PENDING")).andExpect(jsonPath("$.attempts").value(0));
            drain();
            send(get(BASE + "/" + id), auditor).andExpect(jsonPath("$.status").value("SENT"));
            // A sent notification cannot be retried again.
            send(post(BASE + "/" + id + "/retry"), manager).andExpect(status().isUnprocessableContent());
        }

        @Test
        void aCancelledNotificationIsNeverSent() throws Exception {
            String id = queue(email("cancel"), "Hi", "Body");
            send(post(BASE + "/" + id + "/cancel"), manager).andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("CANCELLED"));
            drain();
            send(get(BASE + "/" + id), auditor).andExpect(jsonPath("$.status").value("CANCELLED"))
                    .andExpect(jsonPath("$.attempts").value(0));
            send(post(BASE + "/" + id + "/cancel"), manager).andExpect(status().isUnprocessableContent());
            send(get(BASE + "/" + UUID.randomUUID()), auditor).andExpect(status().isNotFound());
            send(get(BASE + "/" + UUID.randomUUID() + "/attempts"), auditor).andExpect(status().isNotFound());
        }

        @Test
        void aNotificationLeasedByAnotherWorkerIsSkipped() throws Exception {
            String id = queue(email("lease"), "Hi", "Body");
            jdbc.update("update notifications set locked_until = now() + interval '5 minutes' where id = ?::uuid", id);
            drain();
            send(get(BASE + "/" + id), auditor).andExpect(jsonPath("$.status").value("PENDING"))
                    .andExpect(jsonPath("$.attempts").value(0));
            // The lease expires (worker died): the notification is picked up again.
            jdbc.update("update notifications set locked_until = now() - interval '1 second' where id = ?::uuid", id);
            drain();
            send(get(BASE + "/" + id), auditor).andExpect(jsonPath("$.status").value("SENT"));
        }
    }

    @Nested
    class Templates {

        @Test
        void seededTemplatesAreListedAndReadable() throws Exception {
            send(get(TEMPLATES), auditor).andExpect(status().isOk())
                    .andExpect(jsonPath("$.content[0].code").value("ACCOUNT_OPENED"));
            send(get(TEMPLATES + "/MFA_CODE"), auditor).andExpect(status().isOk())
                    .andExpect(jsonPath("$.sensitive").value(true));
            send(get(TEMPLATES + "/UNKNOWN_ONE"), auditor).andExpect(status().isNotFound());
        }

        @Test
        void templatesCanBeCreatedAndUpdatedWithOptimisticLocking() throws Exception {
            String code = "TEST_" + UUID.randomUUID().toString().replace("-", "").substring(0, 8).toUpperCase();
            send(post(TEMPLATES), admin, newTemplate(code)).andExpect(status().isCreated())
                    .andExpect(header().string("Location", startsWith("http://localhost/api/v1/notification-templates/")))
                    .andExpect(jsonPath("$.channel").value("EMAIL")).andExpect(jsonPath("$.version").value(0));
            send(post(TEMPLATES), admin, newTemplate(code)).andExpect(status().isConflict());

            send(put(TEMPLATES + "/" + code), admin,
                    "{\"subjectTemplate\":\"New {{x}}\",\"bodyTemplate\":\"Changed {{x}}\",\"version\":0}")
                    .andExpect(status().isOk()).andExpect(jsonPath("$.bodyTemplate").value("Changed {{x}}"))
                    .andExpect(jsonPath("$.version").value(1));
            send(put(TEMPLATES + "/" + code), admin, "{\"bodyTemplate\":\"Stale\",\"version\":0}")
                    .andExpect(status().isConflict());
            send(put(TEMPLATES + "/NOPE_NOPE"), admin, "{\"bodyTemplate\":\"x\"}").andExpect(status().isNotFound());

            send(get(TEMPLATES + "/" + code + "/history"), admin).andExpect(status().isOk())
                    .andExpect(jsonPath("$.length()").value(2))
                    .andExpect(jsonPath("$[0].templateVersion").value(1))
                    .andExpect(jsonPath("$[0].bodyTemplate").value("Changed {{x}}"))
                    .andExpect(jsonPath("$[1].templateVersion").value(0));
            send(get(TEMPLATES + "/" + code + "/history"), auditor).andExpect(status().isForbidden());

            send(post(BASE), teller, "{\"templateCode\":\"" + code + "\",\"recipient\":\"" + email("tpl")
                    + "\",\"params\":{\"x\":\"42\"}}").andExpect(status().isCreated())
                    .andExpect(jsonPath("$.body").value("Changed 42"));
        }
    }

    // ---- helpers ----

    private static String email(String name) {
        return name + "-" + UUID.randomUUID().toString().substring(0, 8) + "@bank.test";
    }

    private static String adHoc(String recipient, String subject, String body, String externalId) {
        return "{\"recipient\":\"" + recipient + "\",\"subject\":\"" + subject + "\",\"body\":\"" + body + "\""
                + (externalId == null ? "" : ",\"externalId\":\"" + externalId + "\"") + "}";
    }

    private static String newTemplate(String code) {
        return "{\"code\":\"" + code + "\",\"bodyTemplate\":\"Body {{x}}\",\"subjectTemplate\":\"Subject\"}";
    }

    private String queue(String recipient, String subject, String body) throws Exception {
        String json = send(post(BASE), teller, adHoc(recipient, subject, body, null))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(json, "$.id");
    }

    /** Runs the worker until nothing more is due (failed ones wait for their backoff, so this terminates). */
    private void drain() {
        while (processor.processDueBatch() > 0) {
            // keep going
        }
    }

    private void makeDue(String id) {
        jdbc.update("update notifications set next_attempt_at = now() - interval '1 second' where id = ?::uuid and status = 'PENDING'", id);
    }

    private String recipientOf(String id) {
        return jdbc.queryForObject("select recipient from notifications where id = ?::uuid", String.class, id);
    }

    private int outboxCount(String id, String eventType) {
        List<Integer> counts = jdbc.queryForList(
                "select count(*) from outbox_events where aggregate_id = ?::uuid and event_type = ?", Integer.class, id, eventType);
        return counts.get(0);
    }

    private static MockHttpServletRequestBuilder get(String url) {
        return MockMvcRequestBuilders.get(url);
    }

    private static MockHttpServletRequestBuilder post(String url) {
        return MockMvcRequestBuilders.post(url);
    }

    private static MockHttpServletRequestBuilder put(String url) {
        return MockMvcRequestBuilders.put(url);
    }

    private ResultActions send(MockHttpServletRequestBuilder request, TestUser user) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + identity.tokenFor(user)));
    }

    private ResultActions send(MockHttpServletRequestBuilder request, TestUser user, String body) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + identity.tokenFor(user))
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }
}
