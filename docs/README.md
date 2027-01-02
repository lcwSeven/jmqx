# JMQX Documentation Index / 文档目录

All user-facing guides, tutorials, domain models, operations handbooks, configuration references, and the interactive REST API Explorer are published on the bilingual official documentation portal (English & Simplified Chinese):

- **English Docs Portal**: [https://lcwseven.github.io/jmqx/docs/introduction/overview](https://lcwseven.github.io/jmqx/docs/introduction/overview)
- **简体中文文档站**: [https://lcwseven.github.io/jmqx/zh-Hans/docs/introduction/overview](https://lcwseven.github.io/jmqx/zh-Hans/docs/introduction/overview)
- **Interactive REST API Explorer**: [https://lcwseven.github.io/jmqx/api](https://lcwseven.github.io/jmqx/api)

The `docs/` directory in this repository keeps only **engineering contracts, design blueprints, benchmarks, and shared assets**:

## Engineering Contracts & Blueprints

- [REST API OpenAPI 3.0.3 Spec / REST API 规范](openapi.yaml)
- [Reproducible Benchmarks & Interop Matrix / 可复现压测报告与互通矩阵](BENCHMARKS.md)
- [Architecture Design Blueprint / 架构设计方案](10-architecture-design.md)
- [SPI Extension Guide (`jmqx-spi`) / SPI 扩展开发指南](SPI_GUIDE.md)
- [Java Code Style & Engineering Standard / 代码规范](CODE_STYLE.md)
- [Brand & Architecture Assets (`docs/assets/`)](assets/)

## Related Repository Guides

- [Official Helm Chart (`deploy/helm/jmqx`)](../deploy/helm/jmqx/values.yaml)
- [Standalone SPI Plugin Demo (`examples/spi-plugin-demo`)](../examples/spi-plugin-demo/README.md)
- [JMH Microbenchmarks & Load Generator (`jmqx-bench`)](../jmqx-bench/README.md)
- [Changelog (English)](../CHANGELOG.md) · [更新日志（中文）](../CHANGELOG.zh-CN.md)
