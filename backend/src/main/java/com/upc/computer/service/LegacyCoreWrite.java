package com.upc.computer.service;

import com.upc.computer.common.BusinessException;

/** Raw row edits cannot represent a validated production or stock transition. */
public final class LegacyCoreWrite {
    private LegacyCoreWrite() {}
    public static BusinessException rejected() {
        return new BusinessException(409,"该通用直写入口已停用，请使用现有业务流程提交，历史数据保持保留");
    }
}
