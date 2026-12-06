package com.upc.training.contracts;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
class InventoryRmiContractTest {
    @Test void existingUnicodeAccountNamesKeepTheirExactSignedIdentity(){var query=SignedQuery.issue(7,"张 操作员","OPERATOR","inventory.query","MAT-001","a".repeat(32),secret);query.verify(secret,"inventory.query","MAT-001");assertThat(query.username()).isEqualTo("张 操作员");}
    final String secret="s".repeat(64);
    SignedQuery valid(){return SignedQuery.issue(1,"planner","PLANNER","inventory.query","MAT-001","a".repeat(32),secret);}
    @Test void signedQueryBindsIdentityPurposeAndActualArguments(){var query=valid();assertThat(query.signature()).matches("[0-9a-f]{64}");query.verify(secret,"inventory.query","MAT-001");}
    @Test void changingArgumentsOrPurposeCannotReuseAuthority(){var query=valid();assertThatThrownBy(()->query.verify(secret,"inventory.query","MAT-002")).isInstanceOf(IllegalArgumentException.class);assertThatThrownBy(()->query.verify(secret,"workorder.trace","MAT-001")).isInstanceOf(IllegalArgumentException.class);}
    @Test void expiredOrTamperedRoleIsRejected(){var q=valid();var changed=new SignedQuery(q.userId(),q.username(),"ADMIN",q.issuedAt(),q.nonce(),q.purpose(),q.argumentsHash(),q.traceId(),q.signature());assertThatThrownBy(()->changed.verify(secret,"inventory.query","MAT-001")).isInstanceOf(IllegalArgumentException.class);var old=new SignedQuery(q.userId(),q.username(),q.role(),q.issuedAt()-120,q.nonce(),q.purpose(),q.argumentsHash(),q.traceId(),q.signature());assertThatThrownBy(()->old.verify(secret,"inventory.query","MAT-001")).isInstanceOf(IllegalArgumentException.class);}
}
