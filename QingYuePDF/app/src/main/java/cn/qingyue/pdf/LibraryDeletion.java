package cn.qingyue.pdf;

import android.content.Context;
import java.io.IOException;
import java.util.ArrayList;

/** Confirmation is valid only for one particular trip to the trash. */
final class LibraryDeletion {
    private LibraryDeletion() { }

    static TrashManager.Deletion.CommitResult delete(Context app, LibraryItem confirmed) throws IOException {
        if (confirmed == null || !confirmed.isTrashed()) throw new IOException("只能彻底删除最近删除中的资料");
        try (DocumentEditLease.Reservation reservation = DocumentEditLease.reserve(app, confirmed.id)) {
            synchronized (LibraryStore.FILE_TRANSACTIONS) {
                LibraryStore.State current = LibraryStore.loadFresh(app);
                if (!current.allowSave || !current.damaged.isEmpty()) throw new IOException("请先修复资料库索引");
                LibraryItem live = null;
                ArrayList<LibraryItem> remaining = new ArrayList<>();
                for (LibraryItem row : current.items) {
                    if (confirmed.id.equals(row.id)) live = row;
                    else remaining.add(row);
                }
                if (live == null || !live.isTrashed() || live.trashedAt != confirmed.trashedAt
                        || !live.type.equals(confirmed.type)) {
                    throw new IOException("资料已还原、移除或重新删除，请刷新后再操作");
                }
                TrashManager.Deletion deletion = TrashManager.stagePermanentDelete(app, live);
                try {
                    // A concurrent restore/rename after staging must fail the index commit.
                    LibraryStore.saveIfRevision(app, current.revision, remaining, current.folders);
                } catch (IOException | RuntimeException failure) {
                    try { deletion.rollback(); }
                    catch (IOException rollback) {
                        failure.addSuppressed(rollback);
                        throw new IOException("删除未完成，暂存文件已保留，将在启动时重试恢复", failure);
                    }
                    throw failure;
                }
                // Staging already moved the owned files and invalidated stale saves.
                return deletion.commit();
            }
        }
    }
}
