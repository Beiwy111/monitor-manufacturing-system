package com.upc.training.integration;
import com.upc.training.contracts.SignedQuery;
import com.upc.training.contracts.SoapCodec;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
class OrderTraceSoapTest {
    @Test void actualSoapEnvelopeCarriesTheBoundWorkOrderAndIdentity(){var identity=SignedQuery.issue(1,"manager","MANAGER","workorder.trace","WO1","a".repeat(32),"s".repeat(64));var parsed=SoapCodec.parse(SoapCodec.request("WO1",identity));assertThat(parsed.workOrderNo()).isEqualTo("WO1");parsed.identity().verify("s".repeat(64),"workorder.trace","WO1");}
    @Test void externalEntitiesAndWrongOperationsAreRejected(){assertThatThrownBy(()->SoapCodec.parse("<!DOCTYPE doc [<!ENTITY x SYSTEM 'file:///etc/passwd'>]><doc>&x;</doc>")).isInstanceOf(IllegalArgumentException.class);assertThatThrownBy(()->SoapCodec.parse("<Envelope><Body><DeleteOrder/></Body></Envelope>")).isInstanceOf(IllegalArgumentException.class);}
}
