package com.corejbh.pocketcore.esplora

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The conversions from Core's JSON to Esplora's, checked field by field.
 *
 * These are the values a wallet's balance is made of - satoshis, a confirmation
 * height, a Merkle position - so a test here is not formatting: it is the
 * difference between a wallet that shows the right amount and one that shows a
 * tenth of it because the API it was written against counts in satoshis while
 * the node it is talking to counts in BTC.
 */
class EsploraModelsTest {

    private fun blockReply(bits: String = "207fffff"): JSONObject = JSONObject(
        """
        {
          "hash": "0f9188f13cb7b2c9e5c7b8f9b6a4c3d2e1f0a9b8c7d6e5f4a3b2c1d0e9f8a7b6",
          "confirmations": 1,
          "height": 0,
          "version": 1,
          "versionHex": "00000001",
          "merkleroot": "4a5e1e4baab89f3a32518a88c31bc87f618f76673e2cc77ab2127b7afdeda33b",
          "time": 1296688602,
          "mediantime": 1296688602,
          "nonce": 2,
          "bits": "$bits",
          "difficulty": 4.656542373906925e-10,
          "chainwork": "0000000000000000000000000000000000000000000000000000000000000002",
          "nTx": 1,
          "tx": ["4a5e1e4baab89f3a32518a88c31bc87f618f76673e2cc77ab2127b7afdeda33b"],
          "size": 285,
          "strippedsize": 285,
          "weight": 816
        }
        """.trimIndent()
    )

    @Test
    fun `a block keeps Esplora's names and turns bits back into a number`() {
        val json = EsploraBlockJson.fromBlock(blockReply())
        assertEquals("0f9188f13cb7b2c9e5c7b8f9b6a4c3d2e1f0a9b8c7d6e5f4a3b2c1d0e9f8a7b6", json.getString("id"))
        assertEquals(0L, json.getLong("height"))
        assertEquals(1296688602L, json.getLong("timestamp"))
        assertEquals(1L, json.getLong("tx_count"))
        assertEquals(285L, json.getLong("size"))
        assertEquals(816L, json.getLong("weight"))
        // "207fffff" as a number, not as Core's hex string.
        assertEquals(0x207fffffL, json.getLong("bits"))
        assertEquals(
            "4a5e1e4baab89f3a32518a88c31bc87f618f76673e2cc77ab2127b7afdeda33b",
            json.getString("merkle_root")
        )
        // The genesis block has no previous hash, and Esplora spells that null.
        assertTrue(json.isNull("previousblockhash"))
    }

    @Test
    fun `a pruned block is described by its header and says what it cannot measure`() {
        val header = JSONObject(
            """
            {
              "hash": "00000000000000000002a7c4c1e48d76c5a37902165a270156b7a8d72728a054",
              "confirmations": 120000,
              "height": 500000,
              "version": 4,
              "versionHex": "00000004",
              "merkleroot": "c14c8c8a5c6c4b0c8b9a3f0e1d2c3b4a59687766554433221100ffeeddccbbaa",
              "time": 1413410472,
              "mediantime": 1413409343,
              "nonce": 1390152672,
              "bits": "1d00ffff",
              "difficulty": 34620494705.942,
              "chainwork": "00000000000000000000000000000000000000000000000000000000",
              "nTx": 861,
              "previousblockhash": "00000000000000000001a2b3c4d5e6f708192a3b4c5d6e7f8091a2b3c4d5e6f7"
            }
            """.trimIndent()
        )
        val json = EsploraBlockJson.fromHeader(header)
        assertEquals(500000L, json.getLong("height"))
        assertEquals(1413410472L, json.getLong("timestamp"))
        assertEquals(0x1d00ffffL, json.getLong("bits"))
        assertEquals(
            "00000000000000000001a2b3c4d5e6f708192a3b4c5d6e7f8091a2b3c4d5e6f7",
            json.getString("previousblockhash")
        )
        // Honest nulls, not zeros: the bytes that had a size and a weight are gone.
        assertTrue(json.isNull("size"))
        assertTrue(json.isNull("weight"))
        assertTrue(json.isNull("tx_count"))
    }

    private fun transactionReply(): JSONObject = JSONObject(
        """
        {
          "txid": "aa6c1b0e9e3a2d4c5b6a7f8091a2b3c4d5e6f708192a3b4c5d6e7f8091a2b3c4",
          "hash": "bb7d2c1f0f4b3e5d6c7b8a900b1c2d3e4f5a6b7c8d9e0f1a2b3c4d5e6f7a8b9c",
          "version": 2,
          "size": 226,
          "vsize": 144,
          "weight": 574,
          "locktime": 0,
          "vin": [
            {
              "txid": "1111111111111111111111111111111111111111111111111111111111111111",
              "vout": 0,
              "scriptSig": {"asm": "", "hex": ""},
              "txinwitness": ["30440220abc", "02def"],
              "sequence": 4294967293,
              "prevout": {
                "generated": false,
                "height": 800000,
                "value": 0.00150000,
                "scriptPubKey": {
                  "asm": "0 79be667ef9dcbbac55a06295ce870b07029bfcdb2dce28d959f2815b16f81798",
                  "hex": "001479be667ef9dcbbac55a06295ce870b07029bfcdb2dce28d959f2815b16f81798",
                  "address": "bc1qw508d6qejxtdg4y5r3zarvary0c5xw7kv8f3t4",
                  "type": "witness_v0_keyhash"
                }
              }
            }
          ],
          "vout": [
            {
              "value": 0.00100000,
              "n": 0,
              "scriptPubKey": {
                "asm": "0 751e76e8199196d454941c45d1b3a323f1433bd6",
                "hex": "0014751e76e8199196d454941c45d1b3a323f1433bd6",
                "address": "bc1q...",
                "type": "witness_v0_keyhash"
              }
            },
            {
              "value": 0.00048000,
              "n": 1,
              "scriptPubKey": {
                "asm": "OP_RETURN 68656c6c6f",
                "hex": "6a0568656c6c6f",
                "type": "nulldata"
              }
            }
          ],
          "hex": "020000000001...",
          "blockhash": "2222222222222222222222222222222222222222222222222222222222222222",
          "confirmations": 3,
          "time": 1735689600,
          "blocktime": 1735689600
        }
        """.trimIndent()
    )

    @Test
    fun `a transaction's amounts are satoshis and its fee is inputs minus outputs`() {
        val tx = transactionReply()
        val status = EsploraTxStatus.confirmed(800001, tx.getString("blockhash"), 1735689600)
        val json = EsploraTxJson.fromRpc(tx, status)

        assertEquals("aa6c1b0e9e3a2d4c5b6a7f8091a2b3c4d5e6f708192a3b4c5d6e7f8091a2b3c4", json.getString("txid"))
        assertEquals(2L, json.getLong("version"))
        assertEquals(0L, json.getLong("locktime"))
        assertEquals(226L, json.getLong("size"))
        assertEquals(574L, json.getLong("weight"))

        // 0.00150000 BTC in, 0.00100000 + 0.00048000 out, in satoshis.
        val vout = json.getJSONArray("vout")
        assertEquals(100_000L, vout.getJSONObject(0).getLong("value"))
        assertEquals(48_000L, vout.getJSONObject(1).getLong("value"))
        assertEquals("v0_p2wpkh", vout.getJSONObject(0).getString("scriptpubkey_type"))
        assertEquals("op_return", vout.getJSONObject(1).getString("scriptpubkey_type"))
        // No address on an OP_RETURN, and the key is absent rather than empty.
        assertTrue(!vout.getJSONObject(1).has("scriptpubkey_address"))
        assertEquals(2_000L, json.getLong("fee"))

        val vin = json.getJSONArray("vin")
        val input = vin.getJSONObject(0)
        assertEquals(150_000L, input.getJSONObject("prevout").getLong("value"))
        assertEquals("1111111111111111111111111111111111111111111111111111111111111111", input.getString("txid"))
        assertEquals(2, input.getJSONArray("witness").length())
        assertEquals(4294967293L, input.getLong("sequence"))
        assertTrue(!input.getBoolean("is_coinbase"))

        val confirmation = json.getJSONObject("status")
        assertTrue(confirmation.getBoolean("confirmed"))
        assertEquals(800001L, confirmation.getLong("block_height"))
        assertEquals(1735689600L, confirmation.getLong("block_time"))
    }

    @Test
    fun `an unconfirmed transaction has only a confirmed flag`() {
        val tx = transactionReply().apply { remove("blockhash") }
        val json = EsploraTxJson.fromRpc(tx, EsploraTxStatus.UNCONFIRMED)
        val status = json.getJSONObject("status")
        assertTrue(!status.getBoolean("confirmed"))
        assertTrue(!status.has("block_height"))
    }

    @Test
    fun `a coinbase transaction has no fee and no previous output`() {
        val coinbase = JSONObject(
            """
            {
              "txid": "4a5e1e4baab89f3a32518a88c31bc87f618f76673e2cc77ab2127b7afdeda33b",
              "version": 1,
              "size": 204,
              "weight": 816,
              "locktime": 0,
              "vin": [
                {
                  "coinbase": "04ffff001d0104455468652054696d65732030332f4a616e2f32303039204368616e",
                  "sequence": 4294967295
                }
              ],
              "vout": [
                {
                  "value": 50.00000000,
                  "n": 0,
                  "scriptPubKey": {
                    "asm": "04678afdb0fe5548271967f1a67130b7105cd6a828e03909a67962e0ea1f61",
                    "hex": "4104678afdb0fe5548271967f1a67130b7105cd6a828e03909a67962e0ea1f61",
                    "type": "pubkey"
                  }
                }
              ]
            }
            """.trimIndent()
        )
        val json = EsploraTxJson.fromRpc(coinbase, EsploraTxStatus.confirmed(0, "00".repeat(32), 1296688602))
        val input = json.getJSONArray("vin").getJSONObject(0)
        assertTrue(input.getBoolean("is_coinbase"))
        assertTrue(input.isNull("prevout"))
        assertEquals("0".repeat(64), input.getString("txid"))
        // Esplora's fee is a plain number; a coinbase pays none, and a client
        // that deserializes the transaction cannot take a null there.
        assertEquals(0L, json.getLong("fee"))
        assertTrue(!json.isNull("fee"))
        assertEquals(5_000_000_000L, json.getJSONArray("vout").getJSONObject(0).getLong("value"))
        assertEquals("p2pk", json.getJSONArray("vout").getJSONObject(0).getString("scriptpubkey_type"))
    }

    @Test
    fun `the status of an unconfirmed transaction has no height`() {
        val json = EsploraTxStatus.UNCONFIRMED.toJson()
        assertTrue(!json.getBoolean("confirmed"))
        assertNull(json.opt("block_hash"))
    }

    @Test
    fun `a fee this node cannot compute is zero rather than absent`() {
        // Verbosity 2 without a prevout: the node found the transaction but not
        // the coin it spends, so the input total is unknown.
        val tx = transactionReply().apply {
            getJSONArray("vin").getJSONObject(0).remove("prevout")
        }
        val json = EsploraTxJson.fromRpc(tx, EsploraTxStatus.UNCONFIRMED)
        assertEquals(0L, json.getLong("fee"))
        assertTrue(!json.isNull("fee"))
        // The input is still described, with a null prevout instead of a value.
        assertTrue(json.getJSONArray("vin").getJSONObject(0).isNull("prevout"))
    }

    @Test
    fun `a block's status carries only what is true of the chain it is in`() {
        val header = JSONObject(
            """
            {
              "hash": "0f9188f13cb7b2c9e5c7b8f9b6a4c3d2e1f0a9b8c7d6e5f4a3b2c1d0e9f8a7b6",
              "confirmations": 120000,
              "height": 500000,
              "nextblockhash": "1111111111111111111111111111111111111111111111111111111111111111",
              "time": 1413410472
            }
            """.trimIndent()
        )
        val status = EsploraBlockStatus.fromHeader(header)
        assertTrue(status.inBestChain)
        assertEquals(500000L, status.height)
        assertEquals("1".repeat(64), status.nextBest)
        val json = status.toJson()
        assertTrue(json.getBoolean("in_best_chain"))
        assertEquals(500000L, json.getLong("height"))
        assertEquals("1".repeat(64), json.getString("next_best"))

        // The tip: in the chain, no child.
        val tip = EsploraBlockStatus.fromHeader(header.apply { remove("nextblockhash") })
        assertTrue(tip.inBestChain)
        assertEquals(500000L, tip.height)
        assertNull(tip.nextBest)
        assertTrue(tip.toJson().isNull("next_best"))

        // A block on a side chain: Core reports -1 confirmations, and this chain
        // has neither a height nor a child for it.
        val stale = EsploraBlockStatus.fromHeader(
            header.apply { put("confirmations", -1) }
        )
        assertTrue(!stale.inBestChain)
        assertNull(stale.height)
        assertNull(stale.nextBest)
        assertTrue(stale.toJson().isNull("height"))
    }

    @Test
    fun `an output's spend status is one key when unspent and the spender when spent`() {
        val unspent = EsploraOutputStatus(spent = false).toJson()
        assertTrue(!unspent.getBoolean("spent"))
        assertEquals(1, unspent.length())

        val spent = EsploraOutputStatus(
            spent = true,
            txid = "aa".repeat(32),
            vin = 3L,
            status = EsploraTxStatus.confirmed(840_000L, "bb".repeat(32), 1710000000L)
        ).toJson()
        assertTrue(spent.getBoolean("spent"))
        assertEquals("a".repeat(64), spent.getString("txid"))
        assertEquals(3L, spent.getLong("vin"))
        assertEquals(840_000L, spent.getJSONObject("status").getLong("block_height"))

        // Spent, but by a transaction this node cannot name: the keys are there
        // and null, which is what a client reading them by name expects.
        val unknown = EsploraOutputStatus(spent = true).toJson()
        assertTrue(unknown.getBoolean("spent"))
        assertTrue(unknown.isNull("txid"))
        assertTrue(unknown.isNull("vin"))
        assertTrue(unknown.isNull("status"))
    }

    @Test
    fun `a Merkle proof keeps its branch, position and height`() {
        val proof = EsploraMerkleProof(800000, listOf("aa".repeat(32), "bb".repeat(32)), 3)
        val json = proof.toJson()
        assertEquals(800000L, json.getLong("block_height"))
        assertEquals(3, json.getInt("pos"))
        assertEquals(2, json.getJSONArray("merkle").length())
    }

    @Test
    fun `an unspent output carries its value in satoshis and its status`() {
        val json = EsploraUtxo(
            txid = "cc".repeat(32),
            vout = 1,
            valueSat = 12_345,
            status = EsploraTxStatus.confirmed(840000, "dd".repeat(32), 1710000000)
        ).toJson()
        assertEquals(12_345L, json.getLong("value"))
        assertEquals(1, json.getInt("vout"))
        assertEquals(840000L, json.getJSONObject("status").getLong("block_height"))
    }
}
