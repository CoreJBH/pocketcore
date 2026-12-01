package com.corejbh.pocketcore.electrum

/**
 * A real block, exactly as Bitcoin Core 32.1 reports it on a regtest chain.
 *
 * Captured from a node that mined a block holding a coinbase and three
 * payments (all of them segwit):
 *
 *   - `getblock <hash> 0` is the raw bytes the parser reads;
 *   - `getblock <hash> 2` is the same block decoded by Core itself, which is
 *     the expectation the test compares against;
 *   - `getblockheader <hash>` carries the merkle root a branch is verified
 *     against.
 *
 * Nothing here was written by hand: every hash below is Core's own answer, so
 * a bug in the parser cannot hide behind a matching bug in the expectation.
 */
internal object ElectrumBlockFixture {

    const val HEIGHT = 106L
    const val MERKLE_ROOT = "b565221047f3383cdad0b65eef67339e9cc0c8c9c1dd5d9ef4671daa218dc140"

    val RAW_BLOCK = """
        0000002082262c79bafdec10b5e1c2b518f3d82ee22df69a96fd8991ebf94f81f393d67e40c18d21aa1d67f49e5dddc1
        c9c8c09c9e3367ef5eb6d0da3c38f347102265b58dc70e6bffff7f200400000004020000000001010000000000000000
        000000000000000000000000000000000000000000000000ffffffff02016afeffffff020c13062a01000000160014d2
        47653cbd678c6cb09118a975664e2a16a247860000000000000000266a24aa21a9edcbcfba29598e7ef3c9ccc443fadf
        6a9d7c346ac8501cf9de5f4704439c5d9ede012000000000000000000000000000000000000000000000000000000000
        0000000069000000020000000001010db22a6ce2eab282a2bbfd6e48abb87e045dc1efe453851975da2378ac761bf600
        00000000fdffffff024059730700000000160014ddc63a700b6267a8976f2d13ce306fc02a93b959bc8d922201000000
        1600144e513b69b98ab7392d27a6f2155cb901258d11c30247304402200a9b8c113e82e8c32941471c8e512285f662ed
        aaa1d9b503fdc924b2616f8c8602202696909d1c4336985082a4770cb0c014a8e21a0ad064510429749cc529c0dc0201
        21035a1eede0be59380897edd803083942296dead89caa80c0c0e8a88268fd967eae69000000020000000001012a4c28
        1e80d2d4c1203c5480d4dc31e0eaee235584e3af20377d6f235e2b672e0000000000fdffffff023c7e8d250100000016
        001413e930917edc2323657263430fa88a8ed55ed415c068780400000000160014d247653cbd678c6cb09118a975664e
        2a16a24786024730440220331f7879058d779e20b2b0da5ad04627acaf8fbc0afd57006adfca8c2f45ae00022033beed
        db2a795470dfaf120ff60c622d17484499cdb4dc40d329a2e4fb20fd650121035a1eede0be59380897edd80308394229
        6dead89caa80c0c0e8a88268fd967eae6900000002000000000101b5b51d0926709027b6cd6db070f4cc9ba1661e1080
        1f00b2d1dad967b5d239d40000000000fdffffff027cf60a270100000016001477cd41174a42c5e8dbbbc6bb86cc3631
        ac54545d80f0fa02000000001600149260ae6bab6e2f0fb84e28c82a87a4aa7c6a270402473044022072412600433473
        0368c6a0b72016b55683de0d63377a8ef74c117b130101e308022074fa09286c6a34865d3fe3f3a009b742f4923b7ce1
        c3e6ddf0227ed3144f4a640121035a1eede0be59380897edd803083942296dead89caa80c0c0e8a88268fd967eae6900
        0000
    """.trimIndent().replace("\n", "")

    val TXIDS = listOf(
        "f7b8fa1c4ee274b3da427c741b95b125ef65e8b2b01f5bccefba4bccbd8599e3",
        "5e7cb174e151ee50ca3d4e7013a3704c5b25a93c9b9d40e2e7557629ee7d2a1d",
        "6c9cdce0be9fa13aab8d7c41f968c7d335cd79310e369cbba9240fde4063eba4",
        "b1ce8d6f2a09b8a9bf4769401340767ecd2ad8bdd95abf7d154356c3cda79cc1",
    )

    /** Per transaction: the outpoints it spends, and whether it is a coinbase. */
    val INPUTS: List<Pair<List<Pair<String, Int>>, Boolean>> = listOf(
        Pair(emptyList(), true),
        Pair(listOf("f61b76ac7823da75198553e4efc15d047eb8ab486efdbba282b2eae26c2ab20d" to 0), false),
        Pair(listOf("2e672b5e236f7d3720afe3845523eeeae031dcd480543c20c1d4d2801e284c2a" to 0), false),
        Pair(listOf("d439d2b567d9dad1b2001f80101e66a19bccf470b06dcdb627907026091db5b5" to 0), false),
    )

    /** Per transaction: (output index, satoshis, scriptPubKey hex). */
    val OUTPUTS: List<List<Triple<Int, Long, String>>> = listOf(
        listOf(Triple(0, 5000008460L, "0014d247653cbd678c6cb09118a975664e2a16a24786"), Triple(1, 0L, "6a24aa21a9edcbcfba29598e7ef3c9ccc443fadf6a9d7c346ac8501cf9de5f4704439c5d9ede")),
        listOf(Triple(0, 125000000L, "0014ddc63a700b6267a8976f2d13ce306fc02a93b959"), Triple(1, 4874997180L, "00144e513b69b98ab7392d27a6f2155cb901258d11c3")),
        listOf(Triple(0, 4924997180L, "001413e930917edc2323657263430fa88a8ed55ed415"), Triple(1, 75000000L, "0014d247653cbd678c6cb09118a975664e2a16a24786")),
        listOf(Triple(0, 4949997180L, "001477cd41174a42c5e8dbbbc6bb86cc3631ac54545d"), Triple(1, 50000000L, "00149260ae6bab6e2f0fb84e28c82a87a4aa7c6a2704")),
    )

    /** Per transaction: the merkle branch Core's block header verifies against. */
    val MERKLE_BRANCHES: List<List<String>> = listOf(
        listOf("5e7cb174e151ee50ca3d4e7013a3704c5b25a93c9b9d40e2e7557629ee7d2a1d", "c50835bfec6edac1a5d51dc4cca2047ca8006e662a0f697cea0c6c425f52c763"),
        listOf("f7b8fa1c4ee274b3da427c741b95b125ef65e8b2b01f5bccefba4bccbd8599e3", "c50835bfec6edac1a5d51dc4cca2047ca8006e662a0f697cea0c6c425f52c763"),
        listOf("b1ce8d6f2a09b8a9bf4769401340767ecd2ad8bdd95abf7d154356c3cda79cc1", "3b948c8cd2d24028a532780ce190cb98761eb36d347e702fa766f1242496abd3"),
        listOf("6c9cdce0be9fa13aab8d7c41f968c7d335cd79310e369cbba9240fde4063eba4", "3b948c8cd2d24028a532780ce190cb98761eb36d347e702fa766f1242496abd3"),
    )

    /** A scriptPubKey from this block and its Electrum scripthash. */
    val SCRIPTHASHES: List<Pair<String, String>> = listOf(
        "0014d247653cbd678c6cb09118a975664e2a16a24786" to "eb0e5fe8916bdb510670ad6be1b31e553a90255da2f3951807ab1201cf79865c",
        "0014ddc63a700b6267a8976f2d13ce306fc02a93b959" to "af7eea8b668ee7e62f692c421973c1ff354bc1a67bddb90c9a949c1242762a2f",
        "001413e930917edc2323657263430fa88a8ed55ed415" to "b9fe6a1dadcde63723dfac880f26aff279631eef802ea20d9f2344782f536294",
        "001477cd41174a42c5e8dbbbc6bb86cc3631ac54545d" to "1e509bf6c1eddd3ff00560499cd4a059610dc65af5b47da37fe69692f7b7b8e9",
    )

    /**
     * A mempool transaction, as `getrawtransaction <txid> 0` returns it.
     *
     * The same bytes Core decoded into the fields below, captured before the
     * block above was mined. A transaction on its own exercises the parser
     * without a block around it - which is how every new payment reaches this
     * server first.
     */
    const val MEMPOOL_TX_HEX =
        "02000000000101606803070d66c2106a2499d1465b9a1f44b64370ac6a5fac0b490af81122b42400000000" +
            "00fdffffff024059730700000000160014fcb6f3a20467345b1d11f7edccac1392e6124bc0bc8d92220100" +
            "0000160014c99b2f1b1b9b726fd10e12df1e3ebd2df746283802473044022041d1f8a603504fba945d2a43" +
            "37db601c6a6bdd6ba5c995e0e664b16e4e5e581402200c7b9c5e512da6359f1316c40f569007358fbcbe53" +
            "402671adc8262baf21a20501210397b826f094eab2f10b570803eeac3770f09706d2444aad67fc9b859066" +
            "a33e2665000000"

    const val MEMPOOL_TXID = "309fc7d22fdbdf7d7b8153a75195559e1cb8e15d1f274cfa12c76062784652d8"

    val MEMPOOL_INPUTS: List<Pair<String, Int>> = listOf(
        "24b42211f80a490bac5f6aac7043b6441f9a5b46d199246a10c2660d07036860" to 0
    )

    val MEMPOOL_OUTPUTS: List<Triple<Int, Long, String>> = listOf(
        Triple(0, 125_000_000L, "0014fcb6f3a20467345b1d11f7edccac1392e6124bc0"),
        Triple(1, 4_874_997_180L, "0014c99b2f1b1b9b726fd10e12df1e3ebd2df7462838")
    )
}
