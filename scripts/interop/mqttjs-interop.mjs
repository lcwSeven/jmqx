#!/usr/bin/env node
/*
 * Copyright 2026 The JMQX Authors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

import assert from "node:assert/strict";
import mqtt from "mqtt";

const HOST = process.env.JMQX_HOST || "127.0.0.1";
const MQTT_PORT = Number(process.env.JMQX_MQTT_PORT || "1883");
const WS_PORT = Number(process.env.JMQX_WS_PORT || "8083");
const WS_PATH = process.env.JMQX_WS_PATH || "/mqtt";
const TIMEOUT_MS = 10_000;

const TCP_URL = `mqtt://${HOST}:${MQTT_PORT}`;
const WS_URL = `ws://${HOST}:${WS_PORT}${WS_PATH.startsWith("/") ? WS_PATH : `/${WS_PATH}`}`;
const RUN_ID = `${Date.now()}-${Math.floor(Math.random() * 10000)}`;

function connectClient(url, options) {
  return new Promise((resolve, reject) => {
    const client = mqtt.connect(url, {
      reconnectPeriod: 0,
      connectTimeout: TIMEOUT_MS,
      ...options,
    });
    const timer = setTimeout(() => {
      client.end(true);
      reject(new Error(`Connect timeout for ${options.clientId} -> ${url}`));
    }, TIMEOUT_MS);
    client.once("connect", () => {
      clearTimeout(timer);
      resolve(client);
    });
    client.once("error", (err) => {
      clearTimeout(timer);
      client.end(true);
      reject(err);
    });
  });
}

function subscribeAsync(client, topic, options = {}) {
  return new Promise((resolve, reject) => {
    client.subscribe(topic, options, (err, granted) => {
      if (err) {
        reject(err);
      } else {
        resolve(granted);
      }
    });
  });
}

function publishAsync(client, topic, payload, options = {}) {
  return new Promise((resolve, reject) => {
    client.publish(topic, payload, options, (err) => {
      if (err) {
        reject(err);
      } else {
        resolve();
      }
    });
  });
}

function closeClient(client) {
  if (!client) {
    return Promise.resolve();
  }
  return new Promise((resolve) => {
    const timer = setTimeout(() => {
      client.end(true);
      resolve();
    }, 2000);
    client.end(false, {}, () => {
      clearTimeout(timer);
      resolve();
    });
  });
}

function waitForMessage(client, predicate, timeoutMs = TIMEOUT_MS) {
  return new Promise((resolve, reject) => {
    const timer = setTimeout(() => {
      client.off("message", onMessage);
      reject(new Error(`Timed out waiting for matching message (${timeoutMs}ms)`));
    }, timeoutMs);
    function onMessage(topic, payload, packet) {
      if (!predicate || predicate(topic, payload, packet)) {
        clearTimeout(timer);
        client.off("message", onMessage);
        resolve({ topic, payload, packet });
      }
    }
    client.on("message", onMessage);
  });
}

function sleep(ms) {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

async function runCase(name, fn) {
  try {
    await fn();
    console.log(`[PASS] ${name}`);
  } catch (err) {
    console.error(`[FAIL] ${name}: ${err?.stack || err}`);
    throw err;
  }
}

async function main() {
  console.log(`MQTT.js interop suite -> TCP=${TCP_URL}, WS=${WS_URL}`);

  await runCase("MQTT 5.0 TCP QoS 0/1/2 + properties", async () => {
    const sub = await connectClient(TCP_URL, { clientId: `js-v5-sub-${RUN_ID}`, protocolVersion: 5 });
    const pub = await connectClient(TCP_URL, { clientId: `js-v5-pub-${RUN_ID}`, protocolVersion: 5 });
    try {
      for (const qos of [0, 1, 2]) {
        const topic = `interop/js/${RUN_ID}/v5/q${qos}`;
        await subscribeAsync(sub, topic, { qos });
        const msgPromise = waitForMessage(sub, (t) => t === topic);
        await publishAsync(pub, topic, Buffer.from(`hello-q${qos}`), {
          qos,
          properties: {
            contentType: "text/plain",
            responseTopic: `reply/js/${RUN_ID}`,
            correlationData: Buffer.from(`corr-${qos}`),
            messageExpiryInterval: 60,
            userProperties: {
              "trace-id": `js-trace-${qos}`,
              origin: "mqttjs",
            },
          },
        });
        const { payload, packet } = await msgPromise;
        assert.equal(payload.toString("utf8"), `hello-q${qos}`);
        assert.equal(packet.properties?.contentType, "text/plain");
        assert.equal(packet.properties?.responseTopic, `reply/js/${RUN_ID}`);
        assert.equal(packet.properties?.correlationData?.toString("utf8"), `corr-${qos}`);
        assert.equal(packet.properties?.userProperties?.["trace-id"], `js-trace-${qos}`);
        assert.equal(packet.properties?.userProperties?.origin, "mqttjs");
        const expiry = packet.properties?.messageExpiryInterval;
        assert.ok(expiry === undefined || (expiry > 0 && expiry <= 60), `unexpected expiry=${expiry}`);
      }
    } finally {
      await Promise.all([closeClient(sub), closeClient(pub)]);
    }
  });

  await runCase("MQTT 5.0 WebSocket QoS 1 + userProperties", async () => {
    const sub = await connectClient(WS_URL, { clientId: `js-ws-sub-${RUN_ID}`, protocolVersion: 5 });
    const pub = await connectClient(WS_URL, { clientId: `js-ws-pub-${RUN_ID}`, protocolVersion: 5 });
    try {
      const topic = `interop/js/${RUN_ID}/ws`;
      await subscribeAsync(sub, topic, { qos: 1 });
      const msgPromise = waitForMessage(sub, (t) => t === topic);
      await publishAsync(pub, topic, "ws-payload", {
        qos: 1,
        properties: { userProperties: { transport: "ws" } },
      });
      const { payload, packet } = await msgPromise;
      assert.equal(payload.toString("utf8"), "ws-payload");
      assert.equal(packet.properties?.userProperties?.transport, "ws");
    } finally {
      await Promise.all([closeClient(sub), closeClient(pub)]);
    }
  });

  await runCase("MQTT 3.1.1 TCP QoS 1 round-trip", async () => {
    const sub = await connectClient(TCP_URL, { clientId: `js-v3-sub-${RUN_ID}`, protocolVersion: 4 });
    const pub = await connectClient(TCP_URL, { clientId: `js-v3-pub-${RUN_ID}`, protocolVersion: 4 });
    try {
      const topic = `interop/js/${RUN_ID}/v311`;
      await subscribeAsync(sub, topic, { qos: 1 });
      const msgPromise = waitForMessage(sub, (t) => t === topic);
      await publishAsync(pub, topic, "v311-ok", { qos: 1 });
      const { payload } = await msgPromise;
      assert.equal(payload.toString("utf8"), "v311-ok");
    } finally {
      await Promise.all([closeClient(sub), closeClient(pub)]);
    }
  });

  await runCase("MQTT 5.0 shared subscriptions ($share)", async () => {
    const w1 = await connectClient(TCP_URL, { clientId: `js-share-1-${RUN_ID}`, protocolVersion: 5 });
    const w2 = await connectClient(TCP_URL, { clientId: `js-share-2-${RUN_ID}`, protocolVersion: 5 });
    const pub = await connectClient(TCP_URL, { clientId: `js-share-pub-${RUN_ID}`, protocolVersion: 5 });
    try {
      const groupFilter = `$share/js-workers-${RUN_ID}/js/tasks/${RUN_ID}/+`;
      const received1 = [];
      const received2 = [];
      w1.on("message", (_topic, payload) => received1.push(payload.toString("utf8")));
      w2.on("message", (_topic, payload) => received2.push(payload.toString("utf8")));
      await subscribeAsync(w1, groupFilter, { qos: 1 });
      await subscribeAsync(w2, groupFilter, { qos: 1 });
      await sleep(150);

      const total = 12;
      for (let i = 0; i < total; i += 1) {
        await publishAsync(pub, `js/tasks/${RUN_ID}/batch`, `task-${i}`, { qos: 1 });
      }
      const deadline = Date.now() + TIMEOUT_MS;
      while (received1.length + received2.length < total && Date.now() < deadline) {
        await sleep(50);
      }
      const all = [...received1, ...received2];
      assert.equal(all.length, total, `expected ${total} total deliveries, got ${all.length} (w1=${received1.length}, w2=${received2.length})`);
      assert.equal(new Set(all).size, total, "duplicate delivery detected across shared subscribers");
      assert.ok(received1.length > 0 && received2.length > 0, `expected both workers to receive messages (w1=${received1.length}, w2=${received2.length})`);
    } finally {
      await Promise.all([closeClient(w1), closeClient(w2), closeClient(pub)]);
    }
  });

  await runCase("Retained message replay & clear", async () => {
    const topic = `interop/js/${RUN_ID}/retained`;
    const pub = await connectClient(TCP_URL, { clientId: `js-ret-pub-${RUN_ID}`, protocolVersion: 5 });
    let sub1;
    let sub2;
    try {
      await publishAsync(pub, topic, "sticky-value", { qos: 1, retain: true });
      await sleep(100);

      sub1 = await connectClient(TCP_URL, { clientId: `js-ret-s1-${RUN_ID}`, protocolVersion: 5 });
      const replayPromise = waitForMessage(sub1, (t) => t === topic);
      await subscribeAsync(sub1, topic, { qos: 1 });
      const replayed = await replayPromise;
      assert.equal(replayed.payload.toString("utf8"), "sticky-value");
      assert.equal(replayed.packet.retain, true);

      await publishAsync(pub, topic, Buffer.alloc(0), { qos: 1, retain: true });
      await sleep(100);

      sub2 = await connectClient(TCP_URL, { clientId: `js-ret-s2-${RUN_ID}`, protocolVersion: 5 });
      let unexpected = false;
      sub2.on("message", (t) => {
        if (t === topic) {
          unexpected = true;
        }
      });
      await subscribeAsync(sub2, topic, { qos: 1 });
      await sleep(300);
      assert.equal(unexpected, false, "retained message was not cleared by zero-length payload");
    } finally {
      await Promise.all([closeClient(sub1), closeClient(sub2), closeClient(pub)]);
    }
  });

  await runCase("MQTT 5.0 noLocal subscription option", async () => {
    const topic = `interop/js/${RUN_ID}/nolocal`;
    const selfClient = await connectClient(TCP_URL, { clientId: `js-nl-self-${RUN_ID}`, protocolVersion: 5 });
    const peerClient = await connectClient(TCP_URL, { clientId: `js-nl-peer-${RUN_ID}`, protocolVersion: 5 });
    try {
      let selfReceived = false;
      selfClient.on("message", (t) => {
        if (t === topic) {
          selfReceived = true;
        }
      });
      await subscribeAsync(selfClient, topic, { qos: 1, nl: true });
      await subscribeAsync(peerClient, topic, { qos: 1 });
      const peerPromise = waitForMessage(peerClient, (t) => t === topic);
      await publishAsync(selfClient, topic, "no-echo", { qos: 1 });
      const peerMsg = await peerPromise;
      assert.equal(peerMsg.payload.toString("utf8"), "no-echo");
      await sleep(300);
      assert.equal(selfReceived, false, "noLocal=true client unexpectedly received its own publish");
    } finally {
      await Promise.all([closeClient(selfClient), closeClient(peerClient)]);
    }
  });

  await runCase("Last Will delivery on ungraceful TCP drop", async () => {
    const willTopic = `interop/js/${RUN_ID}/will`;
    const observer = await connectClient(TCP_URL, { clientId: `js-will-obs-${RUN_ID}`, protocolVersion: 5 });
    const sender = await connectClient(TCP_URL, {
      clientId: `js-will-snd-${RUN_ID}`,
      protocolVersion: 5,
      will: {
        topic: willTopic,
        payload: Buffer.from("js-offline"),
        qos: 1,
        retain: false,
      },
    });
    try {
      await subscribeAsync(observer, willTopic, { qos: 1 });
      const willPromise = waitForMessage(observer, (t) => t === willTopic);
      await sleep(100);
      sender.stream.destroy();
      const willMsg = await willPromise;
      assert.equal(willMsg.payload.toString("utf8"), "js-offline");
    } finally {
      sender.end(true);
      await closeClient(observer);
    }
  });

  console.log("All 7 MQTT.js interoperability checks passed.");
}

main().catch((err) => {
  console.error("MQTT.js interop suite failed:", err?.message || err);
  process.exit(1);
});
