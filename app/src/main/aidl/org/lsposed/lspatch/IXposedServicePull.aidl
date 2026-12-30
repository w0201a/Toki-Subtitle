// Client-side wire contract for the existing LSPatch v1.2 companion pull service.
// Protocol reference: JingMatrix/LSPatch v1.2, manager/src/main/aidl/org/lsposed/lspatch/IXposedServicePull.aidl.
// This declares only the public package/interface/method signature; no manager implementation is included.
package org.lsposed.lspatch;

interface IXposedServicePull {
    boolean requestPush();
}
