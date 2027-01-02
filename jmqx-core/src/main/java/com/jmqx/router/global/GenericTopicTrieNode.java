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

package com.jmqx.router.global;

import java.util.HashMap;
import java.util.Map;

/**
 * Generic trie node with lazy-allocated literal child map to minimize heap footprint.
 *
 * @author liucaiwen
 * @date 2026/4/9
 */
public class GenericTopicTrieNode<V> {
    private Map<String, GenericTopicTrieNode<V>> literalChildren;
    private GenericTopicTrieNode<V> wildcardChild;
    private V terminalValue;
    private V hashValue;

    public GenericTopicTrieNode<V> getOrCreateLiteralChild(String level) {
        if (literalChildren == null) {
            literalChildren = new HashMap<>(4);
        }
        return literalChildren.computeIfAbsent(level, ignored -> new GenericTopicTrieNode<>());
    }

    public GenericTopicTrieNode<V> getLiteralChild(String level) {
        return literalChildren == null ? null : literalChildren.get(level);
    }

    public boolean hasLiteralChildren() {
        return literalChildren != null && !literalChildren.isEmpty();
    }

    public void removeLiteralChild(String level, GenericTopicTrieNode<V> expected) {
        if (literalChildren == null) {
            return;
        }
        literalChildren.remove(level, expected);
        if (literalChildren.isEmpty()) {
            literalChildren = null;
        }
    }

    public GenericTopicTrieNode<V> getOrCreateWildcardChild() {
        if (wildcardChild == null) {
            wildcardChild = new GenericTopicTrieNode<>();
        }
        return wildcardChild;
    }

    public GenericTopicTrieNode<V> getWildcardChild() {
        return wildcardChild;
    }

    public void clearWildcardChild(GenericTopicTrieNode<V> expected) {
        if (wildcardChild == expected) {
            wildcardChild = null;
        }
    }

    public V getTerminalValue() {
        return terminalValue;
    }

    public void setTerminalValue(V terminalValue) {
        this.terminalValue = terminalValue;
    }

    public V getHashValue() {
        return hashValue;
    }

    public void setHashValue(V hashValue) {
        this.hashValue = hashValue;
    }

    public boolean isEmpty() {
        return (literalChildren == null || literalChildren.isEmpty())
            && wildcardChild == null
            && terminalValue == null
            && hashValue == null;
    }

    public void clear() {
        literalChildren = null;
        wildcardChild = null;
        terminalValue = null;
        hashValue = null;
    }
}
