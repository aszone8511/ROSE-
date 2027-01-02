package com.rose.os.core.evolution

import com.rose.os.core.ai.HttpTransport
import org.json.JSONArray
import org.json.JSONObject
import java.util.Base64

data class SearchReplacePatch(
    val path: String,
    val status: String, // "added" or "modified"
    val searchBlock: String = "",
    val replaceBlock: String
)

data class CreatedPrResult(
    val branchName: String,
    val prNumber: Int,
    val prUrl: String,
    val headSha: String,
    val diffSummary: String
)

data class CiRunStatus(
    val headSha: String,
    val status: String,
    val conclusion: String,
    val htmlUrl: String
)

/**
 * Atomic Tier-3 GitHub Evolution PR client using Git Data API (`blobs -> tree -> commit -> ref`).
 * - Enforces `EvolutionAllowlist` (max 3 files, max 25 KB, exact unique search/replace blocks).
 * - Requires fine-grained PAT with ONLY `Contents: RW`, `Pull requests: RW`, `Actions: R`.
 * - Never pushes to `main`; creates Draft PRs and refuses merge unless `pr.head.sha == ciRun.head_sha`
 *   AND `ciRun.conclusion == "success"` AND `biometricApproved == true`.
 */
class GitHubEvolutionClient(
    private val transport: HttpTransport,
    private val apiBase: String = "https://api.github.com"
) {
    private fun authHeaders(pat: String): Map<String, String> = mapOf(
        "Authorization" to "Bearer ${pat.trim()}",
        "Accept" to "application/vnd.github+json",
        "X-GitHub-Api-Version" to "2022-11-28"
    )

    suspend fun createAtomicDraftPr(
        owner: String,
        repo: String,
        baseBranch: String,
        proposalId: String,
        title: String,
        body: String,
        patches: List<SearchReplacePatch>,
        pat: String
    ): Result<CreatedPrResult> {
        if (pat.isBlank()) return Result.failure(IllegalStateException("GitHub PAT is not configured."))
        val headers = authHeaders(pat)

        val preCheck = EvolutionAllowlist.validateBatch(
            patches.map { Triple(it.path, it.status, it.replaceBlock.toByteArray(Charsets.UTF_8).size) }
        )
        if (!preCheck.allowed) {
            return Result.failure(SecurityException(preCheck.reason ?: "Blocked by EvolutionAllowlist."))
        }

        // 1. Fetch base branch ref
        val refRes = transport.get("$apiBase/repos/$owner/$repo/git/ref/heads/$baseBranch", headers)
        if (refRes.code !in 200..299) {
            return Result.failure(IllegalStateException("Failed to fetch base ref ($baseBranch): HTTP ${refRes.code}"))
        }
        val baseCommitSha = runCatching {
            JSONObject(refRes.body).getJSONObject("object").getString("sha")
        }.getOrElse { return Result.failure(it) }

        // 2. Fetch base commit tree SHA
        val commitRes = transport.get("$apiBase/repos/$owner/$repo/git/commits/$baseCommitSha", headers)
        if (commitRes.code !in 200..299) {
            return Result.failure(IllegalStateException("Failed to fetch base commit: HTTP ${commitRes.code}"))
        }
        val baseTreeSha = runCatching {
            JSONObject(commitRes.body).getJSONObject("tree").getString("sha")
        }.getOrElse { return Result.failure(it) }

        // 3. Apply exact unique search/replace blocks & create blobs
        val treeEntries = JSONArray()
        val finalValidation = mutableListOf<Triple<String, String, Int>>()
        val diffLines = mutableListOf<String>()

        for (patch in patches) {
            val normPath = EvolutionAllowlist.normalizePath(patch.path)
                ?: return Result.failure(SecurityException("Invalid patch path '${patch.path}'."))

            val finalContent = if (patch.status.equals("added", ignoreCase = true)) {
                patch.replaceBlock
            } else {
                val fileRes = transport.get("$apiBase/repos/$owner/$repo/contents/$normPath?ref=$baseBranch", headers)
                if (fileRes.code !in 200..299) {
                    return Result.failure(IllegalStateException("Cannot fetch $normPath: HTTP ${fileRes.code}"))
                }
                val b64 = JSONObject(fileRes.body).getString("content").replace("\n", "").replace("\r", "")
                val existing = String(Base64.getDecoder().decode(b64), Charsets.UTF_8)
                val occurrences = countOccurrences(existing, patch.searchBlock)
                if (patch.searchBlock.isBlank() || occurrences != 1) {
                    return Result.failure(
                        IllegalStateException("Search block for $normPath matched $occurrences time(s); exact unique match required.")
                    )
                }
                existing.replaceFirst(patch.searchBlock, patch.replaceBlock)
            }

            finalValidation.add(Triple(normPath, patch.status, patch.replaceBlock.toByteArray(Charsets.UTF_8).size))
            diffLines.add("[${patch.status}] $normPath (${patch.replaceBlock.length} chars)")

            val blobBody = JSONObject()
                .put("content", finalContent)
                .put("encoding", "utf-8")
                .toString()
            val blobRes = transport.postJson("$apiBase/repos/$owner/$repo/git/blobs", headers, blobBody)
            if (blobRes.code !in 200..299) {
                return Result.failure(IllegalStateException("Blob creation failed for $normPath: HTTP ${blobRes.code}"))
            }
            val blobSha = JSONObject(blobRes.body).getString("sha")
            treeEntries.put(
                JSONObject()
                    .put("path", normPath)
                    .put("mode", "100644")
                    .put("type", "blob")
                    .put("sha", blobSha)
            )
        }

        val postCheck = EvolutionAllowlist.validateBatch(finalValidation)
        if (!postCheck.allowed) return Result.failure(SecurityException(postCheck.reason ?: "Post-check failed."))

        // 4. Create atomic tree
        val treeBody = JSONObject()
            .put("base_tree", baseTreeSha)
            .put("tree", treeEntries)
            .toString()
        val treeRes = transport.postJson("$apiBase/repos/$owner/$repo/git/trees", headers, treeBody)
        if (treeRes.code !in 200..299) {
            return Result.failure(IllegalStateException("Tree creation failed: HTTP ${treeRes.code}"))
        }
        val treeSha = JSONObject(treeRes.body).getString("sha")

        // 5. Create commit
        val commitBody = JSONObject()
            .put("message", "evo($proposalId): $title")
            .put("tree", treeSha)
            .put("parents", JSONArray().put(baseCommitSha))
            .toString()
        val newCommitRes = transport.postJson("$apiBase/repos/$owner/$repo/git/commits", headers, commitBody)
        if (newCommitRes.code !in 200..299) {
            return Result.failure(IllegalStateException("Commit creation failed: HTTP ${newCommitRes.code}"))
        }
        val newCommitSha = JSONObject(newCommitRes.body).getString("sha")

        // 6. Create rose-evo/<id> branch ref
        val safeId = proposalId.lowercase().replace(Regex("[^a-z0-9-]"), "-").take(28)
        val branchName = "rose-evo/$safeId"
        val refBody = JSONObject()
            .put("ref", "refs/heads/$branchName")
            .put("sha", newCommitSha)
            .toString()
        val createRefRes = transport.postJson("$apiBase/repos/$owner/$repo/git/refs", headers, refBody)
        if (createRefRes.code !in 200..299) {
            return Result.failure(IllegalStateException("Branch ref creation failed: HTTP ${createRefRes.code}"))
        }

        // 7. Open Draft PR
        val prBody = JSONObject()
            .put("title", "[ROSE Evo] $title")
            .put("head", branchName)
            .put("base", baseBranch)
            .put("body", body)
            .put("draft", true)
            .toString()
        val prRes = transport.postJson("$apiBase/repos/$owner/$repo/pulls", headers, prBody)
        if (prRes.code !in 200..299) {
            return Result.failure(IllegalStateException("Draft PR creation failed: HTTP ${prRes.code}"))
        }
        val prJson = JSONObject(prRes.body)
        return Result.success(
            CreatedPrResult(
                branchName = branchName,
                prNumber = prJson.getInt("number"),
                prUrl = prJson.getString("html_url"),
                headSha = prJson.getJSONObject("head").getString("sha"),
                diffSummary = diffLines.joinToString("\n")
            )
        )
    }

    /** Polls `/actions/runs?branch=...` (requires `Actions: R`, no `Checks: R`). */
    suspend fun pollCiStatus(
        owner: String,
        repo: String,
        branchName: String,
        expectedHeadSha: String,
        pat: String
    ): Result<CiRunStatus> {
        val headers = authHeaders(pat)
        val res = transport.get("$apiBase/repos/$owner/$repo/actions/runs?branch=$branchName&per_page=10", headers)
        if (res.code !in 200..299) {
            return Result.failure(IllegalStateException("Actions run check failed: HTTP ${res.code}"))
        }
        val runs = JSONObject(res.body).optJSONArray("workflow_runs") ?: JSONArray()
        for (i in 0 until runs.length()) {
            val r = runs.optJSONObject(i) ?: continue
            val sha = r.optString("head_sha")
            if (sha == expectedHeadSha) {
                return Result.success(
                    CiRunStatus(
                        headSha = sha,
                        status = r.optString("status", "unknown"),
                        conclusion = r.optString("conclusion", "pending"),
                        htmlUrl = r.optString("html_url")
                    )
                )
            }
        }
        return Result.success(CiRunStatus("", "missing", "head_sha_mismatch", ""))
    }

    /**
     * Strictly refuses merge unless:
     * 1. Owner passed Android BiometricPrompt (`biometricApproved == true`).
     * 2. Live PR `head.sha` equals `expectedHeadSha`.
     * 3. Matching GitHub Actions run has `head_sha == expectedHeadSha` AND `conclusion == "success"`.
     */
    suspend fun mergeIfCiGreen(
        owner: String,
        repo: String,
        prNumber: Int,
        expectedHeadSha: String,
        pat: String,
        biometricApproved: Boolean
    ): Result<String> {
        if (!biometricApproved) {
            return Result.failure(SecurityException("Owner BiometricPrompt approval is required before merging Tier-3 PRs."))
        }
        if (pat.isBlank()) return Result.failure(IllegalStateException("GitHub PAT is not configured."))
        val headers = authHeaders(pat)

        val prRes = transport.get("$apiBase/repos/$owner/$repo/pulls/$prNumber", headers)
        if (prRes.code !in 200..299) {
            return Result.failure(IllegalStateException("Could not verify PR #$prNumber: HTTP ${prRes.code}"))
        }
        val prJson = JSONObject(prRes.body)
        val liveHeadSha = prJson.getJSONObject("head").getString("sha")
        val branch = prJson.getJSONObject("head").getString("ref")
        if (liveHeadSha != expectedHeadSha) {
            return Result.failure(SecurityException("PR head SHA changed ($liveHeadSha != $expectedHeadSha); merge aborted."))
        }

        val ciRes = pollCiStatus(owner, repo, branch, expectedHeadSha, pat).getOrElse {
            return Result.failure(it)
        }
        if (ciRes.headSha != expectedHeadSha || ciRes.conclusion != "success") {
            return Result.failure(
                SecurityException("Refusing merge: CI conclusion is '${ciRes.conclusion}' for SHA ${ciRes.headSha.take(7)} (expected success on ${expectedHeadSha.take(7)}).")
            )
        }

        val mergeBody = JSONObject()
            .put("sha", expectedHeadSha)
            .put("merge_method", "squash")
            .toString()
        val mergeRes = transport.putJson("$apiBase/repos/$owner/$repo/pulls/$prNumber/merge", headers, mergeBody)
        if (mergeRes.code !in 200..299) {
            return Result.failure(IllegalStateException("Merge failed: HTTP ${mergeRes.code}"))
        }
        return Result.success("Merged PR #$prNumber (SHA ${expectedHeadSha.take(7)}) after green CI + Biometric approval.")
    }

    private fun countOccurrences(haystack: String, needle: String): Int {
        if (needle.isEmpty()) return 0
        var count = 0
        var idx = 0
        while (true) {
            val found = haystack.indexOf(needle, idx)
            if (found < 0) break
            count++
            idx = found + needle.length
        }
        return count
    }
}
