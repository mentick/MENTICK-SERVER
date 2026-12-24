package com.mentick.storage.global;

import io.hypersistence.tsid.TSID;
import java.util.EnumSet;
import org.hibernate.engine.config.spi.ConfigurationService;
import org.hibernate.engine.spi.SharedSessionContractImplementor;
import org.hibernate.generator.BeforeExecutionGenerator;
import org.hibernate.generator.EventType;
import org.hibernate.generator.EventTypeSets;
import org.hibernate.generator.GeneratorCreationContext;

public class TsidGenerator implements BeforeExecutionGenerator {

    // 동시에 떠 있는 서버끼리 같은 id를 만들지 않게 서버마다 다른 번호를 쓴다. (0~1023)
    static final String NODE_PROPERTY = "mentick.tsid.node";

    private final TSID.Factory factory;

    public TsidGenerator(Tsid annotation, GeneratorCreationContext context) {
        Object node = context.getServiceRegistry()
                .requireService(ConfigurationService.class)
                .getSettings()
                .get(NODE_PROPERTY);
        if (node == null) {
            throw new IllegalStateException("spring.jpa.properties." + NODE_PROPERTY + " 설정이 필요합니다.");
        }
        this.factory = TSID.Factory.builder()
                .withNodeBits(10)
                .withNode(Integer.parseInt(node.toString()))
                .build();
    }

    @Override
    public Object generate(SharedSessionContractImplementor session, Object owner, Object currentValue,
                           EventType eventType) {
        return factory.generate().toLong();
    }

    @Override
    public EnumSet<EventType> getEventTypes() {
        return EventTypeSets.INSERT_ONLY;
    }
}
