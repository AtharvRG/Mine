// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.core.graph

import com.anchor.core.gateway.Gateway
import com.anchor.core.models.Edge
import com.anchor.core.models.EdgeTypes
import com.anchor.core.models.RawEvent
import com.anchor.core.models.ToolResult
import com.anchor.core.storage.Storage
import com.anchor.core.time.Clock
import kotlinx.serialization.json.Json
import java.util.UUID

/** [GraphActions] through the gateway and the op log, so every change shows in Changes and can be undone. */
class GatewayGraphActions(
    private val gateway: Gateway,
    private val storage: Storage,
    private val clock: Clock,
) : GraphActions {
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun setStatus(nodeId: String, status: String): Boolean =
        gateway.handleUpdateNodeStatus(nodeId, status) is ToolResult.Committed

    override suspend fun moveChild(edge: Edge, newParentId: String): Boolean {
        if (edge.type != EdgeTypes.PART_OF || edge.srcId == newParentId) return false
        if (storage.getNode(newParentId) == null) return false
        val now = clock.now()
        val moved = edge.copy(id = "e_${UUID.randomUUID()}", dstId = newParentId, source = "inferred", origin = "graph_move", createdAt = now, updatedAt = now)
        storage.createEdgeAndCommit(moved, RawEvent("u_${UUID.randomUUID()}", "LINK", "edge", moved.id, afterJson = json.encodeToString(Edge.serializer(), moved), tsUtc = now))
        storage.deleteEdgeAndCommit(edge.id, RawEvent("u_${UUID.randomUUID()}", "UNLINK", "edge", edge.id, beforeJson = json.encodeToString(Edge.serializer(), edge), tsUtc = now))
        return true
    }

    override suspend fun removeEdge(edge: Edge): Boolean {
        val now = clock.now()
        storage.deleteEdgeAndCommit(edge.id, RawEvent("u_${UUID.randomUUID()}", "UNLINK", "edge", edge.id, beforeJson = json.encodeToString(Edge.serializer(), edge), tsUtc = now))
        return true
    }
}
