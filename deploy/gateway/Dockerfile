FROM hashicorp/consul-template:0.42.1 AS consul-template

FROM nginx:1.30.8-alpine
COPY --from=consul-template /bin/consul-template /usr/local/bin/consul-template
COPY gateway.ctmpl /etc/consul-template/gateway.ctmpl
COPY gateway-entrypoint.sh /usr/local/bin/gateway-entrypoint.sh
RUN chmod +x /usr/local/bin/gateway-entrypoint.sh && rm -f /etc/nginx/conf.d/default.conf
ENV CONSUL_ADDR=consul:8500
ENV SEARCH_SERVICE=search
EXPOSE 80
ENTRYPOINT ["gateway-entrypoint.sh"]
