package com.chencohensolution.journal.talk

import com.apollographql.apollo.ApolloClient
import com.apollographql.apollo.api.ApolloResponse
import com.apollographql.apollo.api.Operation
import com.chencohensolution.journal.graphql.DisconnectTalkMutation
import com.chencohensolution.journal.graphql.TalkInviteMutation
import com.chencohensolution.journal.graphql.TalkLinkQuery
import com.chencohensolution.journal.server.ServerError
import com.chencohensolution.journal.server.ServerHttp
import com.chencohensolution.journal.server.firstServerError
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

internal class HttpTalkApi(private val http: ServerHttp) : TalkApi {
    override suspend fun link(): TalkLink? = call {
        data(it.query(TalkLinkQuery()).execute()).talkLink?.let { link ->
            TalkLink(link.name, millis(link.addedAt) ?: 0, link.files, millis(link.lastAddedAt))
        }
    }

    override suspend fun invite(): TalkInvite = call {
        val invite = data(it.mutation(TalkInviteMutation()).execute()).talkInvite
        TalkInvite(invite.link, invite.code, millis(invite.expiresAt) ?: 0)
    }

    override suspend fun disconnect(): Boolean = call { data(it.mutation(DisconnectTalkMutation()).execute()).disconnectTalk }

    /** Wrapped, as a missing link is an answer too and no answer means this phone isn't registered. */
    private suspend fun <T> call(block: suspend (ApolloClient) -> T): T {
        val answer = http.graphql { listOf(block(it)) } ?: throw ServerError("This device isn't registered", null)
        return answer.single()
    }

    private fun <D : Operation.Data> data(response: ApolloResponse<D>): D {
        response.exception?.let { throw it }
        // A server from before Talk refuses the whole document: it doesn't know the field.
        if (response.errors?.any { "Cannot query" in it.message || "unknown field" in it.message.lowercase() } == true) throw TalkUnsupported()
        firstServerError(response.errors)?.let { throw it }
        return response.data ?: throw ServerError("The server sent no answer", null)
    }
}

@OptIn(ExperimentalTime::class)
private fun millis(time: String?): Long? = time?.let { runCatching { Instant.parse(it).toEpochMilliseconds() }.getOrNull() }
