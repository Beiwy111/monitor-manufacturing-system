package com.upc.computer.controller;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.Map;
import static org.assertj.core.api.Assertions.*;
class CrossInstanceStateTest {
    @TempDir Path shared;
    @Test void separateMemoriesReadSharedOriginalButRejectOtherAccountsSessionsAndPaths()throws Exception{
        var a=new ChatImageMemory(shared);var b=new ChatImageMemory(shared);byte[] image={1,2,3};String id=a.save(7,"chat1",image,"png","run1",Map.of());
        assertThat(b.read(7,"chat1",id).bytes()).containsExactly(image);
        assertThatThrownBy(()->b.read(8,"chat1",id)).hasMessageContaining("图片已过期");
        assertThatThrownBy(()->b.read(7,"chat2",id)).hasMessageContaining("图片已过期");
        assertThatThrownBy(()->b.read(7,"chat1","../outside")).hasMessageContaining("图片已过期");
        String json=Files.readString(shared.resolve(id+".json"));json=json.replaceAll("\"expires\":\\d+","\"expires\":1");Files.writeString(shared.resolve(id+".json"),json);
        assertThatThrownBy(()->b.read(7,"chat1",id)).hasMessageContaining("图片已过期");
    }
}
