package com.upc.computer.service;

import com.upc.computer.common.BusinessException;

/** Safe to retry only after the entire transaction has rolled back. */
public class CoreRuntimeVersionConflict extends BusinessException {
    public CoreRuntimeVersionConflict(){super(409,"待办已被其他请求更新，请重新加载后重试");}
}
