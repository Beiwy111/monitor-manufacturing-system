package com.upc.computer.controller;

import com.upc.computer.common.BusinessException;
import com.upc.computer.common.JwtUtil;
import com.upc.computer.service.AuthService;
import java.util.Objects;

/** Ownership comes from the active MES identity, never browser parameters or an LLM. */
final class KnowledgeSession {
    static long owner(JwtUtil jwt, AuthService auth, String authorization) {
        String token=jwt.extractTokenFromHeader(authorization);
        var session=token!=null&&jwt.validateToken(token)?auth.getLoginSession(token):null;
        if(session==null||session.getUserId()==null||session.getUserId()<1)throw new BusinessException(401,"请登录后访问自己的知识库。");
        var current=auth.getCurrentUser(session.getUserId());
        if(current==null||!Integer.valueOf(1).equals(current.getStatus())||!Objects.equals(current.getRoleId(),session.getRoleId()))
            throw new BusinessException(401,"账号状态已变化，请重新登录。");
        return session.getUserId();
    }
}
