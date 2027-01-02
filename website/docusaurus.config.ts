import {themes as prismThemes} from 'prism-react-renderer';
import type {Config} from '@docusaurus/types';
import type * as Preset from '@docusaurus/preset-classic';

const config: Config = {
  title: 'JMQX',
  tagline: 'Cloud-Native Distributed MQTT 3.1.1 & 5.0 Broker Built on Java 25',
  favicon: 'img/logo.svg',

  url: 'https://lcwseven.github.io',
  baseUrl: '/jmqx/',
  organizationName: 'lcwSeven',
  projectName: 'jmqx',
  trailingSlash: false,

  onBrokenLinks: 'throw',

  markdown: {
    format: 'detect',
    mermaid: true,
    hooks: {
      onBrokenMarkdownLinks: 'throw',
    },
  },

  i18n: {
    defaultLocale: 'en',
    locales: ['en', 'zh-Hans'],
    localeConfigs: {
      en: {
        label: 'English',
        htmlLang: 'en-US',
      },
      'zh-Hans': {
        label: '简体中文',
        htmlLang: 'zh-CN',
      },
    },
  },

  themes: [
    '@docusaurus/theme-mermaid',
    [
      '@easyops-cn/docusaurus-search-local',
      {
        hashed: true,
        language: ['en', 'zh'],
        indexBlog: false,
        docsRouteBasePath: '/docs',
        highlightSearchTermsOnTargetPage: true,
      },
    ],
  ],

  presets: [
    [
      'classic',
      {
        docs: {
          sidebarPath: './sidebars.ts',
          routeBasePath: 'docs',
          editUrl: 'https://github.com/lcwSeven/jmqx/edit/master/website/',
          showLastUpdateTime: false,
          lastVersion: '1.2',
          versions: {
            '1.2': {
              label: 'v1.2 (Latest)',
              banner: 'none',
              badge: true,
            },
            current: {
              label: 'next (master)',
              path: 'next',
              banner: 'unreleased',
              badge: true,
            },
          },
        },
        blog: false,
        theme: {
          customCss: './src/css/custom.css',
        },
      } satisfies Preset.Options,
    ],
  ],

  themeConfig: {
    colorMode: {
      defaultMode: 'light',
      disableSwitch: false,
      respectPrefersColorScheme: true,
    },
    docs: {
      sidebar: {
        hideable: true,
        autoCollapseCategories: false,
      },
    },
    mermaid: {
      theme: {
        light: 'neutral',
        dark: 'dark',
      },
    },
    navbar: {
      title: '',
      logo: {
        alt: 'JMQX',
        src: 'img/logo.svg',
        width: 34,
        height: 34,
      },
      items: [
        {
          type: 'docSidebar',
          sidebarId: 'docsSidebar',
          position: 'left',
          label: 'Docs',
        },
        {
          to: '/api',
          label: 'REST API',
          position: 'left',
        },
        {
          to: '/docs/quick-start/download',
          label: 'Download',
          position: 'left',
        },
        {
          to: '/docs/best-practices/benchmarks-and-tuning',
          label: 'Benchmarks',
          position: 'left',
        },
        {
          type: 'docsVersionDropdown',
          position: 'right',
          dropdownActiveClassDisabled: true,
        },
        {
          type: 'localeDropdown',
          position: 'right',
        },
        {
          href: 'https://github.com/lcwSeven/jmqx',
          position: 'right',
          className: 'header-github-link',
          'aria-label': 'GitHub repository',
        },
      ],
    },
    footer: {
      style: 'dark',
      logo: {
        alt: 'JMQX',
        src: 'img/logo.svg',
        width: 36,
        height: 36,
        href: '/',
      },
      links: [
        {
          title: 'Documentation',
          items: [
            {
              label: 'Introduction',
              to: '/docs/introduction/overview',
            },
            {
              label: 'Quick Start',
              to: '/docs/quick-start/installation',
            },
            {
              label: 'Domain Model',
              to: '/docs/domain-model/overview',
            },
            {
              label: 'Configuration Reference',
              to: '/docs/best-practices/configuration-reference',
            },
          ],
        },
        {
          title: 'Community & Resources',
          items: [
            {
              label: 'REST API Explorer',
              to: '/api',
            },
            {
              label: 'GitHub Releases',
              href: 'https://github.com/lcwSeven/jmqx/releases',
            },
            {
              label: 'Issues & Discussions',
              href: 'https://github.com/lcwSeven/jmqx/issues',
            },
            {
              label: 'SPI Plugin Demo',
              href: 'https://github.com/lcwSeven/jmqx/tree/master/examples/spi-plugin-demo',
            },
          ],
        },
        {
          title: 'More',
          items: [
            {
              label: 'GitHub Repository',
              href: 'https://github.com/lcwSeven/jmqx',
            },
            {
              label: 'Helm Chart',
              href: 'https://github.com/lcwSeven/jmqx/tree/master/deploy/helm/jmqx',
            },
            {
              label: 'OpenAPI 3.0.3 Spec',
              href: 'https://github.com/lcwSeven/jmqx/blob/master/docs/openapi.yaml',
            },
            {
              label: 'Apache 2.0 License',
              href: 'https://github.com/lcwSeven/jmqx/blob/master/LICENSE',
            },
          ],
        },
      ],
      copyright: `Copyright © ${new Date().getFullYear()} JMQX Contributors. Licensed under Apache License 2.0.`,
    },
    prism: {
      theme: prismThemes.github,
      darkTheme: prismThemes.dracula,
      additionalLanguages: [
        'java',
        'bash',
        'yaml',
        'json',
        'sql',
        'properties',
        'docker',
        'nginx',
      ],
    },
  } satisfies Preset.ThemeConfig,
};

export default config;
