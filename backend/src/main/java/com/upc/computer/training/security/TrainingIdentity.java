package com.upc.computer.training.security;

import com.upc.computer.common.*;
import com.upc.computer.dto.LoginResponse;
import com.upc.computer.service.AuthService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.*;

/** Resolve trusted account from the existing Redis login session, never request claims. */
@Component
@ConditionalOnProperty(name="mes.training.enabled",havingValue="true")
public class TrainingIdentity {
    private final JwtUtil jwt;private final AuthService auth;
    public TrainingIdentity(JwtUtil jwt,AuthService auth){this.jwt=jwt;this.auth=auth;}
    public LoginResponse requireCurrent(){
        if(!(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes context))throw new BusinessException(401,"登录会话缺失");
        String token=jwt.extractTokenFromHeader(context.getRequest().getHeader("Authorization"));
        var session=token!=null&&jwt.validateToken(token)?auth.getLoginSession(token):null;
        if(session==null||session.getUserId()==null||session.getUsername()==null||session.getRoleCode()==null)throw new BusinessException(401,"登录已失效，请重新登录");return session;
    }
}
