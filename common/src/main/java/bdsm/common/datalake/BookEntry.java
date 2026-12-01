package bdsm.common.datalake;

record BookEntry(int id, String folder, BookFiles files) {

    boolean isComplete() {
        return files.isComplete();
    }
}
