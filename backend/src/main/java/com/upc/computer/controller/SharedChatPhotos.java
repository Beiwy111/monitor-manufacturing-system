package com.upc.computer.controller;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.upc.computer.common.BusinessException;
import java.nio.file.*;
import java.nio.channels.FileChannel;
import java.util.*;
import java.io.IOException;
/** One atomic JSON object contains original, receipt, scope and expiry; no Java deserialization. */
final class SharedChatPhotos {
    private static final Object LOCAL_LOCK=new Object();private final Path directory;private final ObjectMapper json=new ObjectMapper();
    SharedChatPhotos(Path directory){this.directory=directory.toAbsolutePath().normalize();try{Files.createDirectories(this.directory);if(Files.isSymbolicLink(this.directory))throw new IOException();}catch(IOException e){throw new IllegalStateException("Shared image directory unavailable");}}
    String save(ChatImageMemory.Photo photo){
        synchronized(LOCAL_LOCK){try(var channel=FileChannel.open(directory.resolve(".lock"),StandardOpenOption.CREATE,StandardOpenOption.WRITE,LinkOption.NOFOLLOW_LINKS);var lock=channel.lock()){
            byte[] data=json.writeValueAsBytes(photo);if(data.length>20*1024*1024)throw new BusinessException(400,"图片过大");
            List<Path> files;try(var stream=Files.list(directory)){files=stream.filter(p->p.getFileName().toString().matches("[a-f0-9-]{36}\\.json")).sorted(Comparator.comparingLong(this::modified)).toList();}
            long total=0;int count=0;var retained=new ArrayList<Path>();
            for(Path p:files){if(Files.isSymbolicLink(p))continue;try{if(json.readValue(Files.readAllBytes(p),ChatImageMemory.Photo.class).expires()<=System.currentTimeMillis()){Files.delete(p);continue;}}catch(Exception corrupt){Files.delete(p);continue;}total+=Files.size(p);count++;retained.add(p);}
            for(Path p:retained){if(total+data.length<=64L*1024*1024&&count<128)break;total-=Files.size(p);count--;Files.delete(p);}
            String id=UUID.randomUUID().toString();Path temporary=directory.resolve(id+".pending");Files.write(temporary,data,StandardOpenOption.CREATE_NEW);try{Files.move(temporary,directory.resolve(id+".json"),StandardCopyOption.ATOMIC_MOVE);}finally{Files.deleteIfExists(temporary);}return id;
        }catch(IOException e){throw new BusinessException(503,"图片暂存不可用，请稍后重试。");}}
    }
    ChatImageMemory.Photo read(long owner,String session,String id){
        if(id==null||!id.matches("[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}"))throw unavailable();
        Path file=directory.resolve(id+".json");
        try{if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)||Files.size(file)>20L*1024*1024)throw unavailable();var p=json.readValue(Files.readAllBytes(file),ChatImageMemory.Photo.class);if(p.owner()!=owner||!Objects.equals(p.session(),session)||p.expires()<=System.currentTimeMillis())throw unavailable();return p;}
        catch(IOException invalid){throw unavailable();}
    }
    private long modified(Path p){try{return Files.getLastModifiedTime(p,LinkOption.NOFOLLOW_LINKS).toMillis();}catch(IOException e){return 0;}}
    private BusinessException unavailable(){return new BusinessException(404,"当前会话的图片已过期或不可用，请重新上传。");}
}
