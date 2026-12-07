FROM hashicorp/consul-template:0.42.1 AS consul-template

FROM nginx:1.30.8-alpine
LABEL org.opencontainers.image.source="https://github.com/Big-Data-System-Management/stage_3"
LABEL org.opencontainers.image.description="Stage 3 gateway: Nginx serving the web app and routing searches to the instances that Consul reports healthy"
COPY --from=consul-template /bin/consul-template /usr/local/bin/consul-template
COPY devops/gateway/gateway.ctmpl /etc/consul-template/gateway.ctmpl
COPY devops/gateway/gateway-entrypoint.sh /usr/local/bin/gateway-entrypoint.sh
COPY webapp/ /usr/share/nginx/html/
RUN chmod +x /usr/local/bin/gateway-entrypoint.sh && rm -f /etc/nginx/conf.d/default.conf
ENV CONSUL_ADDR=consul:8500
ENV SEARCH_SERVICE=search
EXPOSE 80
ENTRYPOINT ["gateway-entrypoint.sh"]
