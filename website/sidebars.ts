import type {SidebarsConfig} from '@docusaurus/plugin-content-docs';

const sidebars: SidebarsConfig = {
  docsSidebar: [
    {
      type: 'category',
      label: 'Introduction',
      collapsed: false,
      items: [
        'introduction/overview',
        'introduction/protocol-support',
      ],
    },
    {
      type: 'category',
      label: 'Quick Start',
      collapsed: false,
      items: [
        'quick-start/download',
        'quick-start/installation',
        'quick-start/connect-clients',
      ],
    },
    {
      type: 'category',
      label: 'Domain Model',
      collapsed: false,
      items: [
        'domain-model/topics-and-routing',
        'domain-model/sessions-and-storage',
        'domain-model/cluster-topology',
      ],
    },
    {
      type: 'category',
      label: 'Features',
      collapsed: false,
      items: [
        'features/authentication',
        'features/authorization',
        'features/rule-engine',
        'features/data-integration',
        'features/spi-plugins',
      ],
    },
    {
      type: 'category',
      label: 'Deployment & Operations',
      collapsed: false,
      items: [
        'deployment-and-ops/cluster-deployment',
        'deployment-and-ops/kubernetes-and-helm',
        'deployment-and-ops/observability-and-console',
        'deployment-and-ops/failure-drills',
      ],
    },
    {
      type: 'category',
      label: 'Best Practices & Reference',
      collapsed: false,
      items: [
        'best-practices/benchmarks-and-tuning',
        'best-practices/configuration-reference',
      ],
    },
  ],
};

export default sidebars;
