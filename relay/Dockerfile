FROM ubuntu:24.04 AS builder
RUN apt-get update && apt-get install -y --no-install-recommends ca-certificates curl git clang lld
WORKDIR /opt/blood
RUN curl -fsSL https://github.com/anomalyco/blood/releases/download/v0.0.22/blood-0.0.22-linux-x86_64.tar.gz -o blood.tar.gz \
    && echo "f2189452575967f00d754e8a9c67dc6a915f9d8e8110b65514dcf52547e20b7b  blood.tar.gz" | sha256sum -c - \
    && tar xzf blood.tar.gz
WORKDIR /src
COPY package.lock *.blood ./
RUN /opt/blood/blood pkg fetch && /opt/blood/blood check && /opt/blood/blood build --release --frozen -o /mailbox

FROM ubuntu:24.04
COPY --from=builder /mailbox /usr/local/bin/mailbox
ENV NOTIQ_BIND_ALL=1
EXPOSE 8711
USER 65532:65532
ENTRYPOINT ["/usr/local/bin/mailbox"]
