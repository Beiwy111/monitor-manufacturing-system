package com.upc.computer.config;

import com.upc.computer.common.JwtUtil;
import com.upc.computer.common.BusinessException;
import com.upc.computer.dto.LoginResponse;
import com.upc.computer.service.AuthService;
import com.upc.computer.service.LegacyCoreWrite;
import jakarta.servlet.http.*;
import org.springframework.web.servlet.HandlerInterceptor;
import java.util.Set;

public class CoreBusinessAccessInterceptor implements HandlerInterceptor {
    public static final String SESSION_ATTRIBUTE="core.business.verified-session";
    private final JwtUtil jwt;
    private final AuthService auth;
    public CoreBusinessAccessInterceptor(JwtUtil jwt, AuthService auth) {this.jwt=jwt;this.auth=auth;}
    @Override public boolean preHandle(HttpServletRequest req,HttpServletResponse res,Object handler) {
        String path=req.getRequestURI().substring(req.getContextPath().length());
        boolean retired=path.matches("/production/(plan|planItem|workOrder|dispatch|report|progress)/(insert|update|delete)/?")
                ||path.matches("/material/(inventory|transaction)/(insert|update|delete)/?")
                ||path.matches("/quality/(inspection|nonconforming)/(insert|update|delete)/?")
                ||path.equals("/mes/admin/release-occupancy");
        boolean write=!Set.of("GET","HEAD","OPTIONS").contains(req.getMethod());
        boolean legacyWrite=path.matches("/(production|material)/[^/]+/(insert|update|delete)/?");
        // Old @RequestMapping writers also accept GET; they must never escape this gate.
        if(!write&&!retired&&!legacyWrite) return true;
        String token=jwt.extractTokenFromHeader(req.getHeader("Authorization"));
        var session=token!=null&&jwt.validateToken(token)?auth.getLoginSession(token):null;
        if(session==null||session.getUserId()==null||session.getUsername()==null||session.getRoleCode()==null)
            throw new BusinessException(401,"请使用有效登录会话提交业务");
        req.setAttribute(SESSION_ATTRIBUTE,session);
        if(retired) throw LegacyCoreWrite.rejected();
        if(legacyWrite&&!req.getMethod().equals("POST")) throw new BusinessException(405,"基础资料修改必须通过 POST 提交");
        if(path.equals("/mes/action")) return true; // Action-specific policy runs after JSON binding.
        String role=roleKey(session);
        if(role.equals("admin")) return true;
        boolean allowed=path.startsWith("/quality/")?role.equals("quality"):
                path.startsWith("/warehouse/")?role.equals("warehouse"):
                path.startsWith("/production/")?role.equals("planner"):
                path.startsWith("/material/")?Set.of("planner","warehouse","purchase").contains(role):
                path.startsWith("/mes/manager/")?role.equals("manager"):
                path.startsWith("/mes/planner/")?role.equals("planner"):
                path.startsWith("/mes/quality/")?role.equals("quality"):
                path.startsWith("/mes/order/")?role.equals("order"):false;
        if(!allowed) throw new BusinessException(403,"当前登录角色无权执行该业务");
        return true;
    }
    public static String roleKey(LoginResponse session) {
        return switch(session.getRoleCode().toUpperCase(java.util.Locale.ROOT)) {
            case "QC" -> "quality";
            case "PURCHASER" -> "purchase";
            case "SERVICE" -> "aftersale";
            default -> session.getRoleCode().toLowerCase(java.util.Locale.ROOT);
        };
    }
}
