package toki;

interface ITikTokStopService {
    // Shizuku's reserved user service destruction transaction.
    void destroy() = 16777114;
    boolean stop(String targetPackage) = 1;
}
