import {useMemo, useState, type ReactNode} from 'react';
import clsx from 'clsx';
import Translate, {translate} from '@docusaurus/Translate';
import useBaseUrl from '@docusaurus/useBaseUrl';
import specData from '@site/src/data/openapi.json';
import styles from './styles.module.css';

interface OpenApiSchema {
  $ref?: string;
  type?: string;
  example?: unknown;
  default?: unknown;
  enum?: unknown[];
  properties?: Record<string, OpenApiSchema>;
  items?: OpenApiSchema;
  additionalProperties?: OpenApiSchema | boolean;
  description?: string;
}

interface OpenApiParameter {
  name: string;
  in: string;
  required?: boolean;
  description?: string;
  schema?: OpenApiSchema;
}

interface OpenApiResponse {
  description?: string;
  content?: Record<string, {schema?: OpenApiSchema; example?: unknown}>;
}

interface OpenApiOperation {
  summary?: string;
  description?: string;
  tags?: string[];
  security?: Array<Record<string, string[]>>;
  parameters?: OpenApiParameter[];
  requestBody?: {
    required?: boolean;
    content?: Record<string, {schema?: OpenApiSchema; example?: unknown}>;
  };
  responses?: Record<string, OpenApiResponse>;
}

interface OpenApiDoc {
  info?: {title?: string; version?: string; description?: string};
  servers?: Array<{url: string; description?: string}>;
  tags?: Array<{name: string; description?: string}>;
  components?: {
    securitySchemes?: Record<string, {type: string; scheme?: string; name?: string}>;
    schemas?: Record<string, OpenApiSchema>;
  };
  paths?: Record<string, Record<string, OpenApiOperation>>;
}

interface EndpointEntry {
  key: string;
  method: string;
  path: string;
  tag: string;
  operation: OpenApiOperation;
}

const HTTP_METHODS = ['get', 'post', 'put', 'delete', 'patch'];

function resolveSchema(
  schema: OpenApiSchema | undefined,
  schemas: Record<string, OpenApiSchema>,
  depth = 0,
): OpenApiSchema | undefined {
  if (!schema || depth > 5) return schema;
  if (schema.$ref && schema.$ref.startsWith('#/components/schemas/')) {
    const name = schema.$ref.replace('#/components/schemas/', '');
    return resolveSchema(schemas[name], schemas, depth + 1);
  }
  return schema;
}

function buildExample(
  schema: OpenApiSchema | undefined,
  schemas: Record<string, OpenApiSchema>,
  depth = 0,
): unknown {
  if (!schema || depth > 4) return undefined;
  const resolved = resolveSchema(schema, schemas, depth);
  if (!resolved) return undefined;
  if (resolved.example !== undefined) return resolved.example;
  if (resolved.default !== undefined) return resolved.default;
  if (resolved.enum && resolved.enum.length > 0) return resolved.enum[0];
  if (resolved.type === 'object' || resolved.properties) {
    const out: Record<string, unknown> = {};
    for (const [key, prop] of Object.entries(resolved.properties ?? {})) {
      const val = buildExample(prop, schemas, depth + 1);
      if (val !== undefined) out[key] = val;
    }
    return out;
  }
  if (resolved.type === 'array') {
    const item = buildExample(resolved.items, schemas, depth + 1);
    return item !== undefined ? [item] : [];
  }
  if (resolved.type === 'integer' || resolved.type === 'number') return 0;
  if (resolved.type === 'boolean') return false;
  if (resolved.type === 'string') return 'string';
  return undefined;
}

function buildCurl(
  baseUrl: string,
  entry: EndpointEntry,
  schemas: Record<string, OpenApiSchema>,
): string {
  const pathExample = entry.path
    .replace('{clientId}', 'dev-01')
    .replace('{name}', 'debug-dev-01')
    .replace('{id}', 'high_temp_alert')
    .replace('{topic}', 'sensors/room1/data');
  const url = `${baseUrl}${pathExample}`;
  const needsAuth = !(entry.operation.security && entry.operation.security.length === 0);
  const parts = [`curl -X ${entry.method}`];
  if (needsAuth) {
    parts.push(`-u admin:"$ADMIN_PASSWORD"`);
  }
  const jsonContent = entry.operation.requestBody?.content?.['application/json'];
  if (jsonContent) {
    const ex = jsonContent.example ?? buildExample(jsonContent.schema, schemas);
    parts.push(`-H "Content-Type: application/json"`);
    if (ex !== undefined) {
      parts.push(`-d '${JSON.stringify(ex, null, 2)}'`);
    }
  }
  parts.push(`"${url}"`);
  return parts.join(' \\\n  ');
}

function renderInlineCode(text: string | undefined): ReactNode {
  if (!text) return null;
  const parts = text.split(/(`[^`]+`)/g);
  return parts.map((part, idx) =>
    part.startsWith('`') && part.endsWith('`') && part.length >= 2 ? (
      <code key={idx}>{part.slice(1, -1)}</code>
    ) : (
      part
    ),
  );
}

function methodClassName(method: string): string {
  if (method === 'GET') return styles.methodGET;
  if (method === 'POST') return styles.methodPOST;
  if (method === 'PUT') return styles.methodPUT;
  if (method === 'DELETE') return styles.methodDELETE;
  return styles.methodGET;
}

export default function OpenApiViewer(): ReactNode {
  const doc = specData as OpenApiDoc;
  const schemas = doc.components?.schemas ?? {};
  const baseUrl = doc.servers?.[0]?.url ?? 'http://127.0.0.1:18081';
  const specUrl = useBaseUrl('/openapi.yaml');

  const [selectedTag, setSelectedTag] = useState<string>('ALL');
  const [query, setQuery] = useState<string>('');
  const [copiedKey, setCopiedKey] = useState<string | null>(null);

  const endpoints = useMemo<EndpointEntry[]>(() => {
    const list: EndpointEntry[] = [];
    for (const [p, ops] of Object.entries(doc.paths ?? {})) {
      for (const [m, op] of Object.entries(ops)) {
        if (!HTTP_METHODS.includes(m.toLowerCase())) continue;
        list.push({
          key: `${m.toUpperCase()}-${p}`,
          method: m.toUpperCase(),
          path: p,
          tag: op.tags?.[0] ?? 'General',
          operation: op,
        });
      }
    }
    return list;
  }, [doc]);

  const tags = useMemo(() => {
    const declared = doc.tags?.map((t) => t.name) ?? [];
    const seen = new Set(declared);
    for (const ep of endpoints) {
      if (!seen.has(ep.tag)) {
        declared.push(ep.tag);
        seen.add(ep.tag);
      }
    }
    return declared;
  }, [doc, endpoints]);

  const tagDescriptions = useMemo(() => {
    const map = new Map<string, string>();
    for (const t of doc.tags ?? []) {
      if (t.description) map.set(t.name, t.description);
    }
    return map;
  }, [doc]);

  const filteredGroups = useMemo(() => {
    const q = query.trim().toLowerCase();
    const matched = endpoints.filter((ep) => {
      if (selectedTag !== 'ALL' && ep.tag !== selectedTag) return false;
      if (!q) return true;
      return (
        ep.path.toLowerCase().includes(q) ||
        ep.tag.toLowerCase().includes(q) ||
        ep.method.toLowerCase().includes(q) ||
        (ep.operation.summary ?? '').toLowerCase().includes(q) ||
        (ep.operation.description ?? '').toLowerCase().includes(q)
      );
    });
    const groups = new Map<string, EndpointEntry[]>();
    for (const ep of matched) {
      if (!groups.has(ep.tag)) groups.set(ep.tag, []);
      groups.get(ep.tag)!.push(ep);
    }
    return groups;
  }, [endpoints, selectedTag, query]);

  const copyText = async (key: string, text: string) => {
    try {
      await navigator.clipboard.writeText(text);
      setCopiedKey(key);
      setTimeout(() => setCopiedKey((prev) => (prev === key ? null : prev)), 1500);
    } catch {
      // Ignore clipboard permission errors in restricted contexts
    }
  };

  return (
    <div className={styles.container}>
      <div className={styles.header}>
        <div>
          <div className={styles.titleRow}>
            <h1 className={styles.title}>{doc.info?.title ?? 'JMQX REST API'}</h1>
            <span className={styles.versionPill}>v{doc.info?.version ?? '1.2.0'}</span>
          </div>
          <p className={styles.description}>{renderInlineCode(doc.info?.description)}</p>
          <div className={styles.metaRow}>
            <span>
              <Translate id="api.server">Base URL:</Translate> <code>{baseUrl}</code>
            </span>
            {Object.keys(doc.components?.securitySchemes ?? {}).map((scheme) => (
              <span key={scheme} className={styles.securityPill}>
                {scheme}
              </span>
            ))}
          </div>
        </div>
        <a className="button button--primary" href={specUrl} download="jmqx-openapi.yaml">
          <Translate id="api.downloadSpec">Download openapi.yaml</Translate>
        </a>
      </div>

      <div className={styles.controls}>
        <input
          type="search"
          className={styles.searchInput}
          value={query}
          onChange={(e) => setQuery(e.target.value)}
          placeholder={translate({
            id: 'api.searchPlaceholder',
            message: 'Filter endpoints by path, method, tag, or description...',
          })}
          aria-label={translate({
            id: 'api.searchAria',
            message: 'Filter API endpoints',
          })}
        />
        <div className={styles.tagRow}>
          <button
            type="button"
            className={clsx(styles.tagBtn, selectedTag === 'ALL' && styles.tagBtnActive)}
            onClick={() => setSelectedTag('ALL')}>
            <Translate id="api.tagAll">All</Translate> ({endpoints.length})
          </button>
          {tags.map((tag) => {
            const count = endpoints.filter((e) => e.tag === tag).length;
            return (
              <button
                key={tag}
                type="button"
                className={clsx(styles.tagBtn, selectedTag === tag && styles.tagBtnActive)}
                onClick={() => setSelectedTag(tag)}>
                {tag} ({count})
              </button>
            );
          })}
        </div>
      </div>

      {filteredGroups.size === 0 ? (
        <div className={styles.emptyState}>
          <Translate id="api.empty">No endpoints match the current filter.</Translate>
        </div>
      ) : (
        Array.from(filteredGroups.entries()).map(([tag, items]) => (
          <section key={tag} className={styles.tagGroup}>
            <h2 className={styles.tagHeading}>{tag}</h2>
            {tagDescriptions.has(tag) && (
              <p className={styles.tagDesc}>{tagDescriptions.get(tag)}</p>
            )}
            <div className={styles.endpointList}>
              {items.map((entry) => {
                const curl = buildCurl(baseUrl, entry, schemas);
                const reqContent = entry.operation.requestBody?.content?.['application/json'];
                const reqExample =
                  reqContent?.example ?? buildExample(reqContent?.schema, schemas);
                const isPublic =
                  Array.isArray(entry.operation.security) &&
                  entry.operation.security.length === 0;
                return (
                  <details key={entry.key} className={styles.endpointCard}>
                    <summary className={styles.endpointSummary}>
                      <span className={clsx(styles.methodBadge, methodClassName(entry.method))}>
                        {entry.method}
                      </span>
                      <code className={styles.pathText}>{entry.path}</code>
                      {isPublic && (
                        <span className={styles.authHint}>
                          <Translate id="api.public">no auth</Translate>
                        </span>
                      )}
                      <span className={styles.summaryText}>{entry.operation.summary}</span>
                    </summary>
                    <div className={styles.endpointBody}>
                      {entry.operation.description && <p>{renderInlineCode(entry.operation.description)}</p>}

                      {entry.operation.parameters && entry.operation.parameters.length > 0 && (
                        <div>
                          <div className={styles.sectionLabel}>
                            <span>
                              <Translate id="api.parameters">Parameters</Translate>
                            </span>
                          </div>
                          <div className={styles.tableWrap}>
                            <table className={styles.paramTable}>
                              <thead>
                                <tr>
                                  <th>
                                    <Translate id="api.paramName">Name</Translate>
                                  </th>
                                  <th>
                                    <Translate id="api.paramIn">In</Translate>
                                  </th>
                                  <th>
                                    <Translate id="api.paramType">Type</Translate>
                                  </th>
                                  <th>
                                    <Translate id="api.paramDesc">Description</Translate>
                                  </th>
                                </tr>
                              </thead>
                              <tbody>
                                {entry.operation.parameters.map((param) => (
                                  <tr key={`${param.in}-${param.name}`}>
                                    <td>
                                      <code>{param.name}</code>
                                      {param.required ? ' *' : ''}
                                    </td>
                                    <td>{param.in}</td>
                                    <td>
                                      <code>{param.schema?.type ?? 'string'}</code>
                                    </td>
                                    <td>{renderInlineCode(param.description ?? '')}</td>
                                  </tr>
                                ))}
                              </tbody>
                            </table>
                          </div>
                        </div>
                      )}

                      {reqExample !== undefined && (
                        <div>
                          <div className={styles.sectionLabel}>
                            <span>
                              <Translate id="api.requestBody">Request Body (JSON)</Translate>
                            </span>
                          </div>
                          <pre className={styles.codePre}>
                            <code>{JSON.stringify(reqExample, null, 2)}</code>
                          </pre>
                        </div>
                      )}

                      {entry.operation.responses && (
                        <div>
                          <div className={styles.sectionLabel}>
                            <span>
                              <Translate id="api.responses">Responses</Translate>
                            </span>
                          </div>
                          {Object.entries(entry.operation.responses).map(([code, resp]) => {
                            const jsonResp = resp.content?.['application/json'];
                            const example =
                              jsonResp?.example ?? buildExample(jsonResp?.schema, schemas);
                            return (
                              <div key={code} className={styles.responseItem}>
                                <div>
                                  <span className={styles.responseCode}>{code}</span>
                                  <span>{resp.description ?? ''}</span>
                                </div>
                                {example !== undefined && (
                                  <pre className={styles.codePre}>
                                    <code>{JSON.stringify(example, null, 2)}</code>
                                  </pre>
                                )}
                              </div>
                            );
                          })}
                        </div>
                      )}

                      <div>
                        <div className={styles.sectionLabel}>
                          <span>cURL</span>
                          <button
                            type="button"
                            className={styles.copyBtn}
                            onClick={() => copyText(entry.key, curl)}>
                            {copiedKey === entry.key
                              ? translate({id: 'api.copied', message: 'Copied'})
                              : translate({id: 'api.copyCurl', message: 'Copy curl'})}
                          </button>
                        </div>
                        <pre className={styles.codePre}>
                          <code>{curl}</code>
                        </pre>
                      </div>
                    </div>
                  </details>
                );
              })}
            </div>
          </section>
        ))
      )}
    </div>
  );
}
