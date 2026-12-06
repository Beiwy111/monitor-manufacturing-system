package com.upc.computer.controller;

import com.upc.computer.common.*;
import com.upc.computer.service.AuthService;
import com.upc.computer.service.CommandCenterService;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController
@RequestMapping("/mes/dashboard")
public class CommandCenterController {
    private final CommandCenterService service;
    private final JwtUtil jwt;
    private final AuthService auth;
    public CommandCenterController(CommandCenterService service, JwtUtil jwt, AuthService auth) {this.service=service;this.jwt=jwt;this.auth=auth;}

    @GetMapping("/command-center")
    public Result<Map<String,Object>> snapshot(@RequestHeader(value="Authorization",required=false) String header) {
        String token=jwt.extractTokenFromHeader(header);
        var session=token!=null && jwt.validateToken(token)?auth.getLoginSession(token):null;
        if(session==null || session.getUserId()==null)throw new BusinessException(401,"请先登录");
        if(!Set.of("ADMIN","MANAGER").contains(String.valueOf(session.getRoleCode()).toUpperCase(Locale.ROOT)))
            throw new BusinessException(403,"仅生产主管或管理员可查看运营大屏");
        return Result.success(service.snapshot());
    }
}
