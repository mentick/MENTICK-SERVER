package com.mentick.storage.global;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.hibernate.annotations.IdGeneratorType;

// Long PK에 붙이면 저장할 때 TSID(시간순 64비트 숫자)를 만들어 넣는다.
@IdGeneratorType(TsidGenerator.class)
@Target(ElementType.FIELD)
@Retention(RetentionPolicy.RUNTIME)
public @interface Tsid {
}
