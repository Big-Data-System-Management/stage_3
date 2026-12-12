FROM apache/activemq-classic:6.2.0
LABEL org.opencontainers.image.source="https://github.com/Big-Data-System-Management/stage_3"
LABEL org.opencontainers.image.description="Stage 3 broker: ActiveMQ with the redelivery plugin"
COPY docker/activemq/activemq.xml /opt/apache-activemq/conf/activemq.xml
HEALTHCHECK --interval=5s --timeout=5s --retries=24 CMD curl -sf -u admin:admin -H "Origin: http://localhost" "http://localhost:8161/api/jolokia/read/org.apache.activemq:type=Broker,brokerName=localhost/BrokerName" || exit 1
EXPOSE 61616 8161
