package com.negociadororq.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

import javax.sql.DataSource;

import com.factoring.commons.outbox.idempotencia.JdbcConsumoIdempotente;
import com.negociadororq.application.port.output.ClockPort;
import com.negociadororq.application.port.output.EmpresaQuotaOutputPort;
import com.negociadororq.application.port.output.FondeadorQuotaOutputPort;
import com.negociadororq.application.port.output.IndirectFunderOfferSupplierQuotaOutputPort;
import com.negociadororq.application.port.output.UserQuotaOutputPort;
import com.negociadororq.application.service.AuditoriaNegociacionService;
import com.negociadororq.application.service.CorreosReversionService;
import com.negociadororq.application.service.OperadorServiceImpl;
import com.negociadororq.application.service.PagoConciliadoService;
import com.negociadororq.application.service.ReversionExactaService;
import com.negociadororq.domain.model.DescuentoCupos;
import com.negociadororq.domain.model.TipoOperacionPendiente;
import com.negociadororq.infrastructure.kafka.config.PagoConciliadoKafkaConsumerConfig;
import com.negociadororq.infrastructure.kafka.consumer.PagoConciliadoConsumer;
import com.negociadororq.infrastructure.persistence.adapter.EmpresaQuotaAdapter;
import com.negociadororq.infrastructure.persistence.adapter.FondeadorQuotaAdapter;
import com.negociadororq.infrastructure.persistence.adapter.IndirectFunderOfferSupplierQuotaAdapter;
import com.negociadororq.infrastructure.persistence.adapter.OperacionPendienteJdbcAdapter;
import com.negociadororq.infrastructure.persistence.adapter.UserQuotaAdapter;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.kafka.annotation.EnableKafka;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.backoff.FixedBackOff;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;

/**
 * D-16 (J-135) con MySQL y Kafka reales: el evento de pago conciliado llega por el topic al listener real (su fábrica,
 * ConsumoIdempotente JDBC en evento_procesado y PagoConciliadoService con las devoluciones reales de ReversionExactaService)
 * y los cupos vuelven exactamente a su valor anterior a la negociación, con tope en el techo, una sola vez. La auditoría y
 * los correos son dobles (su atomicidad con el outbox ya la cubren ConservacionCuposIT y los tests de la reversión).
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers
@Import({UserQuotaAdapter.class, EmpresaQuotaAdapter.class, FondeadorQuotaAdapter.class,
        IndirectFunderOfferSupplierQuotaAdapter.class, PagoConciliadoKafkaConsumerConfig.class,
        PagoConciliadoConsumer.class, PagoConciliadoKafkaIT.Beans.class})
@TestPropertySource(properties = {
        "spring.flyway.enabled=false",
        "spring.jpa.hibernate.ddl-auto=none",
        "spring.sql.init.mode=always",
        "spring.sql.init.schema-locations=classpath:test-schema/reversion_cupos.sql,"
                + "classpath:test-schema/indirect_funder_offer.sql,"
                + "classpath:test-schema/indirect_funder_offer_supplier_quota.sql,"
                + "classpath:db/migration/V3__operacion_pendiente.sql,"
                + "classpath:db/migration/V8__evento_procesado.sql",
        "topics.pago-conciliado=" + PagoConciliadoKafkaIT.TOPICO
})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class PagoConciliadoKafkaIT {

    static final String TOPICO = "pago.conciliado";

    private static final long USUARIO = 1L;
    private static final long EMPRESA = 30L;
    private static final long EMPRESA_IND = 31L;
    private static final long FONDEADOR = 20L;
    private static final long OFERTA = 77L;
    private static final BigDecimal TECHO = new BigDecimal("9000000.00");
    private static final BigDecimal MONTO = new BigDecimal("950000.37");

    @Container
    @ServiceConnection
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.0")
            .withCreateContainerCmdModifier(c -> c.withName("integrity-e2e-tc-mysql-"
                    + java.util.UUID.randomUUID().toString().substring(0, 8)));

    @Container
    static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:3.8.1")
            .withCreateContainerCmdModifier(c -> c.withName("integrity-e2e-tc-kafka-"
                    + java.util.UUID.randomUUID().toString().substring(0, 8)));

    private static KafkaProducer<String, String> productor;

    @DynamicPropertySource
    static void kafka(DynamicPropertyRegistry registro) {
        registro.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
    }

    @TestConfiguration
    @EnableKafka
    static class Beans {
        @Bean
        OperadorServiceImpl operadorServiceImpl(UserQuotaOutputPort userQuotaPort,
                EmpresaQuotaOutputPort empresaQuotaPort, FondeadorQuotaOutputPort fondeadorQuotaPort) {
            return new OperadorServiceImpl(userQuotaPort, empresaQuotaPort, fondeadorQuotaPort);
        }

        @Bean
        OperacionPendienteJdbcAdapter operacionPendienteJdbcAdapter(JdbcTemplate jdbc,
                NamedParameterJdbcTemplate conNombres) {
            ClockPort reloj = LocalDateTime::now;
            return new OperacionPendienteJdbcAdapter(jdbc, conNombres, reloj);
        }

        @Bean
        AuditoriaNegociacionService auditoriaNegociacionService() {
            return mock(AuditoriaNegociacionService.class);
        }

        @Bean
        ReversionExactaService reversionExactaService(OperacionPendienteJdbcAdapter operaciones,
                OperadorServiceImpl operador, IndirectFunderOfferSupplierQuotaOutputPort indirecto,
                TransactionTemplate tx, AuditoriaNegociacionService auditoria) {
            return new ReversionExactaService(operaciones, operador, indirecto, tx, auditoria,
                    mock(CorreosReversionService.class));
        }

        @Bean
        PagoConciliadoService pagoConciliadoService(OperacionPendienteJdbcAdapter operaciones,
                ReversionExactaService reversion, TransactionTemplate tx, AuditoriaNegociacionService auditoria) {
            return new PagoConciliadoService(operaciones, reversion, tx, auditoria);
        }

        @Bean
        JdbcConsumoIdempotente consumoIdempotente(DataSource dataSource, PlatformTransactionManager transacciones) {
            return new JdbcConsumoIdempotente(dataSource, transacciones, "evento_procesado", Clock.systemUTC());
        }

        /** El mismo nombre que usa la fábrica del listener; sin DLT (aquí no hace falta un KafkaTemplate). */
        @Bean
        DefaultErrorHandler liquidacionErrorHandler() {
            return new DefaultErrorHandler(new FixedBackOff(100L, 1L));
        }
    }

    @Autowired
    JdbcTemplate jdbc;

    @BeforeAll
    static void abrirProductor() {
        productor = new KafkaProducer<>(Map.of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class));
    }

    @AfterAll
    static void cerrarProductor() {
        if (productor != null) {
            productor.close();
        }
    }

    @BeforeEach
    void preparar() {
        for (String tabla : List.of("evento_procesado", "operacion_pendiente", "indirect_funder_offer_supplier_quota",
                "indirect_funder_offer", "user_quota", "`user`", "parametrization", "funder")) {
            jdbc.update("DELETE FROM " + tabla);
        }
        jdbc.update("INSERT INTO `user` (ide_user, username, password) VALUES (?, 'op-1', 'x')", USUARIO);
        // cupos DESPUÉS de negociar: el valor inicial (antes de negociar) era disponible + MONTO
        jdbc.update("INSERT INTO user_quota (quota, current_quota, user_id) VALUES (?, 4000000.11, ?)", TECHO, USUARIO);
        jdbc.update("INSERT INTO parametrization (company_id, quota, current_quota, version) VALUES (?, ?, 5000000.22, 0)",
                EMPRESA, TECHO);
        jdbc.update("INSERT INTO funder (funder_id, supplier_id, supplier_quota, supplier_current_quota, estado,"
                + " aprobado_por_fondeador, activo, version) VALUES (?, ?, ?, 3000000.33, 'APROBADO', 1, 1, 0)",
                FONDEADOR, EMPRESA, TECHO);
        jdbc.update("INSERT INTO indirect_funder_offer (id, supplier_quota_template, cupo_version) VALUES (?, ?, 0)",
                OFERTA, TECHO);
        jdbc.update("INSERT INTO indirect_funder_offer_supplier_quota (offer_id, supplier_id, rate, quota, current_quota,"
                + " original_quota) VALUES (?, ?, 0.0150, ?, 1500000.55, ?)", OFERTA, EMPRESA_IND, TECHO, TECHO);
    }

    private void operacion(String negociacion, String cufe, String estado, List<DescuentoCupos.Descuento> descuentos) {
        jdbc.update("INSERT INTO operacion_pendiente (tipo, clave_natural, estado, datos, intentos, fecha_creacion,"
                + " fecha_actualizacion) VALUES ('CREAR_NEGOCIACION', ?, ?, ?, 0, NOW(3), NOW(3))",
                negociacion + "|" + cufe, estado,
                new DescuentoCupos(descuentos, new DescuentoCupos.Contexto("FACTORING", "PROV", "PAG", "F1")).aJson());
    }

    private static List<DescuentoCupos.Descuento> directo() {
        return List.of(new DescuentoCupos.Descuento(DescuentoCupos.Tipo.OPERADOR, USUARIO, null, MONTO),
                new DescuentoCupos.Descuento(DescuentoCupos.Tipo.EMPRESA, EMPRESA, null, MONTO),
                new DescuentoCupos.Descuento(DescuentoCupos.Tipo.FONDEADOR_FACTORING, FONDEADOR, EMPRESA, MONTO));
    }

    private void publicar(String idEvento, String negociacion, String cufe) {
        String json = "{\"idEvento\":\"" + idEvento + "\",\"negociacionId\":\"" + negociacion + "\",\"cufe\":\"" + cufe
                + "\",\"numeroFactura\":\"F1\",\"fechaConciliacion\":\"2027-01-05T10:00:00\"}";
        productor.send(new ProducerRecord<>(TOPICO, cufe, json));
        productor.flush();
    }

    private String estado(String negociacion, String cufe) {
        return jdbc.queryForObject("SELECT estado FROM operacion_pendiente WHERE tipo = 'CREAR_NEGOCIACION'"
                + " AND clave_natural = ?", String.class, negociacion + "|" + cufe);
    }

    private int marcas() {
        Integer n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM evento_procesado WHERE consumidor = 'negociador.pago-conciliado'", Integer.class);
        return java.util.Objects.requireNonNullElse(n, 0);
    }

    private BigDecimal cupo(String sql, Object... args) {
        return jdbc.queryForObject(sql, BigDecimal.class, args);
    }

    private BigDecimal operador() {
        return cupo("SELECT current_quota FROM user_quota WHERE user_id = ?", USUARIO);
    }

    private BigDecimal empresa() {
        return cupo("SELECT current_quota FROM parametrization WHERE company_id = ?", EMPRESA);
    }

    private BigDecimal fondeador() {
        return cupo("SELECT supplier_current_quota FROM funder WHERE funder_id = ? AND supplier_id = ?", FONDEADOR,
                EMPRESA);
    }

    private BigDecimal indirecto() {
        return cupo("SELECT current_quota FROM indirect_funder_offer_supplier_quota WHERE offer_id = ? AND supplier_id = ?",
                OFERTA, EMPRESA_IND);
    }

    private static void esperar(BooleanSupplier condicion) throws InterruptedException {
        long limite = System.nanoTime() + Duration.ofSeconds(60).toNanos();
        while (!condicion.getAsBoolean()) {
            if (System.nanoTime() > limite) {
                throw new AssertionError("la condición no se cumplió en 60 s");
            }
            Thread.sleep(100);
        }
    }

    /** Espera a que el listener haya consumido todo lo publicado: publica un pago testigo y espera su marca. */
    private void drenar(int marcasEsperadas) throws InterruptedException {
        esperar(() -> marcas() >= marcasEsperadas);
    }

    @Test
    void pagoNormalDevuelveCadaCupoExactamenteASuValorInicial() throws InterruptedException {
        operacion("neg-1", "CUFE-1", "COMPLETADA", directo());

        publicar("pago-conciliado|CUFE-1", "neg-1", "CUFE-1");

        esperar(() -> "PAGADA".equals(estado("neg-1", "CUFE-1")));
        assertThat(operador()).isEqualByComparingTo(new BigDecimal("4000000.11").add(MONTO));
        assertThat(empresa()).isEqualByComparingTo(new BigDecimal("5000000.22").add(MONTO));
        assertThat(fondeador()).isEqualByComparingTo(new BigDecimal("3000000.33").add(MONTO));
        assertThat(marcas()).isEqualTo(1);
    }

    @Test
    void pagoRepetidoMismoIdYOtroIdNoLiberaDosVeces() throws InterruptedException {
        operacion("neg-1", "CUFE-1", "COMPLETADA", directo());

        publicar("pago-conciliado|CUFE-1", "neg-1", "CUFE-1");
        publicar("pago-conciliado|CUFE-1", "neg-1", "CUFE-1");
        publicar("otro-id", "neg-1", "CUFE-1");
        drenar(2);

        assertThat(estado("neg-1", "CUFE-1")).isEqualTo("PAGADA");
        assertThat(operador()).isEqualByComparingTo(new BigDecimal("4000000.11").add(MONTO));
        assertThat(empresa()).isEqualByComparingTo(new BigDecimal("5000000.22").add(MONTO));
        assertThat(fondeador()).isEqualByComparingTo(new BigDecimal("3000000.33").add(MONTO));
    }

    @Test
    void operacionYaRevertidaNoLibera() throws InterruptedException {
        operacion("neg-1", "CUFE-1", "REVERTIDA", directo());

        publicar("pago-conciliado|CUFE-1", "neg-1", "CUFE-1");
        drenar(1);

        assertThat(estado("neg-1", "CUFE-1")).isEqualTo("REVERTIDA");
        assertThat(operador()).isEqualByComparingTo("4000000.11");
        assertThat(empresa()).isEqualByComparingTo("5000000.22");
        assertThat(fondeador()).isEqualByComparingTo("3000000.33");
    }

    @Test
    void sinEventoAjustadaNoSeLiberaNada() throws InterruptedException {
        // AJUSTADA: postliquidación no publica el evento. Un pago de OTRA factura se procesa y esta sigue igual.
        operacion("neg-1", "CUFE-AJ", "COMPLETADA", directo());
        operacion("neg-2", "CUFE-2", "COMPLETADA",
                List.of(new DescuentoCupos.Descuento(DescuentoCupos.Tipo.INDIRECTO, OFERTA, EMPRESA_IND, MONTO)));

        publicar("pago-conciliado|CUFE-2", "neg-2", "CUFE-2");
        esperar(() -> "PAGADA".equals(estado("neg-2", "CUFE-2")));

        assertThat(estado("neg-1", "CUFE-AJ")).isEqualTo("COMPLETADA");
        assertThat(operador()).isEqualByComparingTo("4000000.11");
        assertThat(empresa()).isEqualByComparingTo("5000000.22");
        assertThat(fondeador()).isEqualByComparingTo("3000000.33");
    }

    @Test
    void cupoIndirectoVuelveExacto() throws InterruptedException {
        operacion("neg-3", "CUFE-3", "COMPLETADA",
                List.of(new DescuentoCupos.Descuento(DescuentoCupos.Tipo.OPERADOR, USUARIO, null, MONTO),
                        new DescuentoCupos.Descuento(DescuentoCupos.Tipo.INDIRECTO, OFERTA, EMPRESA_IND, MONTO)));

        publicar("pago-conciliado|CUFE-3", "neg-3", "CUFE-3");

        esperar(() -> "PAGADA".equals(estado("neg-3", "CUFE-3")));
        assertThat(indirecto()).isEqualByComparingTo(new BigDecimal("1500000.55").add(MONTO));
        assertThat(operador()).isEqualByComparingTo(new BigDecimal("4000000.11").add(MONTO));
    }

    @Test
    void conTopeEnElTechoNuncaDevuelveMasDelTecho() throws InterruptedException {
        // tras negociar se recargó el techo (P-22): el disponible está cerca del techo y la devolución se recorta
        jdbc.update("UPDATE user_quota SET current_quota = 8500000.00 WHERE user_id = ?", USUARIO);
        jdbc.update("UPDATE parametrization SET current_quota = 8999999.99 WHERE company_id = ?", EMPRESA);
        jdbc.update("UPDATE funder SET supplier_current_quota = 9000000.00 WHERE funder_id = ?", FONDEADOR);
        jdbc.update("UPDATE indirect_funder_offer_supplier_quota SET current_quota = 8800000.00 WHERE offer_id = ?",
                OFERTA);
        operacion("neg-4", "CUFE-4", "COMPLETADA", List.of(
                new DescuentoCupos.Descuento(DescuentoCupos.Tipo.OPERADOR, USUARIO, null, MONTO),
                new DescuentoCupos.Descuento(DescuentoCupos.Tipo.EMPRESA, EMPRESA, null, MONTO),
                new DescuentoCupos.Descuento(DescuentoCupos.Tipo.FONDEADOR_FACTORING, FONDEADOR, EMPRESA, MONTO),
                new DescuentoCupos.Descuento(DescuentoCupos.Tipo.INDIRECTO, OFERTA, EMPRESA_IND, MONTO)));

        publicar("pago-conciliado|CUFE-4", "neg-4", "CUFE-4");

        esperar(() -> "PAGADA".equals(estado("neg-4", "CUFE-4")));
        assertThat(operador()).isEqualByComparingTo(TECHO);
        assertThat(empresa()).isEqualByComparingTo(TECHO);
        assertThat(fondeador()).isEqualByComparingTo(TECHO);
        assertThat(indirecto()).isEqualByComparingTo(TECHO);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM operacion_pendiente WHERE tipo = ?", Integer.class,
                TipoOperacionPendiente.PAGO_CONCILIADO.name())).isZero();
    }
}
