package com.upc.training.contracts;

/** Match existing Unicode login names without normalization or signature delimiters. */
public final class AccountNames {
    private AccountNames() {}
    public static boolean valid(String value){
        return value!=null&&!value.isBlank()&&value.codePointCount(0,value.length())<=80&&value.codePoints().noneMatch(Character::isISOControl);
    }
}
