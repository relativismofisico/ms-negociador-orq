package com.negociadororq.application.service

import com.mongodb.client.MongoClient
import com.mongodb.client.MongoClients
import com.negociadororq.application.dto.EndosoRequestDto
import com.negociadororq.application.mapper.EstadoFacturaMapper
import com.negociadororq.application.port.output.ClockPort
import com.negociadororq.application.port.output.CompanyOutputPort
import com.negociadororq.application.port.output.EndosoOutputPort
import com.negociadororq.application.port.output.FacturaOutputPort
import com.negociadororq.application.port.output.FondeadorQuotaOutputPort
import com.negociadororq.application.port.output.NegociacionOutputPort
import com.negociadororq.application.port.output.NegociacionPatchOutputPort
import com.negociadororq.application.port.output.UserOutputPort
import com.negociadororq.domain.model.Factura
import com.negociadororq.domain.model.FacturaNegociada
import com.negociadororq.domain.model.FondeadorAsignacion
import com.negociadororq.domain.model.Negociacion
import com.negociadororq.domain.model.Operacion
import com.negociadororq.infrastructure.persistence.adapter.FacturaPatchAdapter
import com.negociadororq.infrastructure.persistence.repository.FacturaPatchRepository
import java.time.LocalDateTime
import org.bson.Document
import org.springframework.data.mongodb.core.MongoTemplate
import org.springframework.data.mongodb.core.SimpleMongoClientDatabaseFactory
import org.testcontainers.containers.MongoDBContainer
import spock.lang.Shared
import spock.lang.Specification
import spock.lang.Unroll

/**
 * L-34 (decisión de John, 2026-12-15): al crear el endoso (FACTORING) o el descuento (CONFIRMING), la factura queda
 * NEGOCIADA con firma EN_REVISION, igual que la aprobación parcial; nunca con el literal ENDOSADA, que no existe en el
 * vocabulario del documento Factura. Servicio real de endoso con el parche real sobre Mongo 7; el resto, dobles.
 */
class EndosoDejaNegociadaEnRevisionIntegracionSpec extends Specification {

    @Shared
    MongoDBContainer mongoDb = new MongoDBContainer("mongo:7.0").withCreateContainerCmdModifier {
        it.withName("integrity-e2e-tc-mongo-" + UUID.randomUUID().toString().substring(0, 8))
    }
    @Shared
    MongoClient cliente
    @Shared
    MongoTemplate mongo

    NegociacionOutputPort negociacionPort = Stub()
    EndosoOutputPort endosoPort = Stub()
    FacturaOutputPort facturaPort = Stub()
    CompanyOutputPort companyPort = Stub() { findByNit(_ as String) >> Optional.empty() }
    UserOutputPort userPort = Stub() { findByUsername(_) >> Optional.empty() }
    ClockPort clock = Stub() { now() >> LocalDateTime.of(2026, 12, 15, 10, 0) }

    def setupSpec() {
        mongoDb.start()
        cliente = MongoClients.create(mongoDb.replicaSetUrl)
        mongo = new MongoTemplate(new SimpleMongoClientDatabaseFactory(cliente, "negociador"))
    }

    def cleanupSpec() {
        cliente?.close()
        mongoDb.stop()
    }

    def setup() {
        mongo.dropCollection("Facturas")
    }

    EndosoDescuentoServiceImpl servicio() {
        new EndosoDescuentoServiceImpl(negociacionPort, endosoPort, facturaPort, Stub(NotificacionService),
                new FacturaPatchAdapter(new FacturaPatchRepository(mongo, new EstadoFacturaMapper())),
                Stub(DocumentoEndosoService), Stub(NegociacionPatchOutputPort), companyPort,
                Stub(FondeadorQuotaOutputPort), userPort, Stub(ReversionExactaService), clock,
                Stub(AuditoriaNegociacionService))
    }

    @Unroll
    def "#tipo: tras crear el endoso o descuento la factura queda NEGOCIADA con firma EN_REVISION, no ENDOSADA"() {
        given: "la factura negociada, tal como la deja la creación de la negociación"
        def doc = new Document([numeroFactura: "FE-L34", cufe: "CUFE-FE-L34", rutPagador: "PAG-L34",
                                rutProveedor : "PROV-L34", estadoNegociacion: "NEGOCIADA", estadoFirma: firmaInicial])
        mongo.getCollection("Facturas").insertOne(doc)
        def id = doc.getObjectId("_id").toHexString()

        def factura = new Factura()
        factura.id = id
        factura.numeroFactura = "FE-L34"
        factura.cufe = "CUFE-FE-L34"
        factura.rutPagador = "PAG-L34"
        factura.rutProveedor = "PROV-L34"
        facturaPort.findByCufe("CUFE-FE-L34") >> Optional.of(factura)

        def negociada = FacturaNegociada.builder().numeroFactura("FE-L34").cufe("CUFE-FE-L34")
                .rutPagador("PAG-L34").rutProveedor("PROV-L34")
                .fondeadores([FondeadorAsignacion.builder().rutFondeador("FOND-L34").nombreFondeador("Fondo").build()])
                .build()
        negociacionPort.findById("NEG-L34") >> Optional.of(Negociacion.builder().id("NEG-L34")
                .tipoOperacion(new Operacion(tipo, "DESC")).facturas([negociada])
                .rutProveedor("PROV-L34").rutPagador("PAG-L34").build())
        endosoPort.existsByNegociacionIdAndNumeroFactura("NEG-L34", "FE-L34") >> false
        endosoPort.save(_) >> { args -> args[0] }

        when:
        def respuesta = servicio().registrarEndoso(EndosoRequestDto.builder().idNegociacion("NEG-L34")
                .rutActor(solicitante).numerosFactura(["FE-L34"]).build())

        then:
        respuesta.facturasEndosadas == ["FE-L34"]
        def guardada = mongo.getCollection("Facturas").find(new Document("_id", doc.getObjectId("_id"))).first()
        guardada.getString("estadoNegociacion") == "NEGOCIADA"
        guardada.getString("estadoFirma") == "EN_REVISION"
        guardada.getBoolean("estadoCreacionEndoso")
        mongo.getCollection("Facturas").countDocuments(new Document("estadoNegociacion", "ENDOSADA")) == 0

        where:
        tipo         | firmaInicial    | solicitante
        "FACTORING"  | "SIN_CESION"    | "PROV-L34"
        "CONFIRMING" | "SIN_DESCUENTO" | "PAG-L34"
    }

    def "una factura VENCIDA no vuelve a la negociación al crear el endoso"() {
        given:
        def doc = new Document([numeroFactura: "FE-L34-V", estadoNegociacion: "VENCIDA", estadoFirma: "SIN_CESION"])
        mongo.getCollection("Facturas").insertOne(doc)
        def parches = new FacturaPatchAdapter(new FacturaPatchRepository(mongo, new EstadoFacturaMapper()))

        when:
        parches.actualizarEstadoPorId(doc.getObjectId("_id").toHexString(),
                com.negociadororq.domain.enums.EstadoFirma.EN_REVISION,
                com.negociadororq.domain.enums.EstadoNegociacion.ENDOSADA)

        then:
        def guardada = mongo.getCollection("Facturas").find(new Document("_id", doc.getObjectId("_id"))).first()
        guardada.getString("estadoNegociacion") == "VENCIDA"
        guardada.getString("estadoFirma") == "SIN_CESION"
    }
}
