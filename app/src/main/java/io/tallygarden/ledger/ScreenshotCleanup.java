package io.tallygarden.ledger;

/** Metadata of the single MediaStore row that was used for recognition. */
final class ScreenshotCleanup {
    final long imageId;
    final String documentId;
    private final long size, modified;

    ScreenshotCleanup(long imageId, String documentId, long size, long modified) {
        this.imageId = imageId;
        this.documentId = documentId;
        this.size = size;
        this.modified = modified;
    }

    static boolean validFolder(String tree) {
        int colon = tree.indexOf(':');
        if (colon <= 0 || tree.contains("\\") || tree.endsWith("/")) return false;
        String path = tree.substring(colon + 1);
        for (String part : path.split("/")) {
            if (part.isEmpty() || part.equals("..") || part.equals(".")) return false;
        }
        return ScreenshotRules.screenshotFolder(path.substring(path.lastIndexOf('/') + 1));
    }

    static boolean directChild(String tree, String document) {
        int slash = document.lastIndexOf('/');
        return slash == tree.length() && document.startsWith(tree + "/") && validFolder(tree)
                && document.length() > slash + 1 && !document.contains("\\")
                && !document.endsWith("/.") && !document.endsWith("/..");
    }

    boolean unchanged(ScreenshotCleanup current) {
        return current != null && imageId > 0 && imageId == current.imageId
                && documentId.equals(current.documentId) && size > 0 && size == current.size
                && modified == current.modified;
    }
}
