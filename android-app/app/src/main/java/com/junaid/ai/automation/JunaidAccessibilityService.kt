
private fun findEditableNode(
    node: AccessibilityNodeInfo,
    hint: String?
): AccessibilityNodeInfo? {

    if (node.isEditable && !node.isPassword) {
        if (hint.isNullOrBlank()) return node

        val nodeText = node.text?.toString().orEmpty()
        val hintText = node.hintText?.toString().orEmpty()
        val description = node.contentDescription?.toString().orEmpty()

        val combined = "$nodeText $hintText $description"

        if (combined.contains(hint, ignoreCase = true)) {
            return node
        }
    }

    for (i in 0 until node.childCount) {
        val child = node.getChild(i) ?: continue

        val result = findEditableNode(child, hint)
        if (result != null) return result
    }

    return null
}
