import { useMutation, useQueryClient } from "@tanstack/react-query";
import { signOut } from "../api/dashboard";
import { useSession } from "../api/useDashboardQuery";
import { buttonClass, SignInLink } from "./PageLayout";

export default function UserMenu() {
  const client = useQueryClient();
  const { data: session } = useSession();
  const signOutMutation = useMutation({
    mutationFn: signOut,
    onSettled: () => {
      client.removeQueries({ queryKey: ["dashboard"] });
      return client.invalidateQueries({ queryKey: ["session"] });
    },
  });

  if (!session?.user) return session?.loginEnabled ? <SignInLink /> : null;
  return (
    <div className="flex items-center justify-between gap-3">
      <span className="truncate text-sm font-medium text-slate-700" title={session.user.name ?? undefined}>
        {session.user.login}
      </span>
      <button type="button" className={buttonClass} disabled={signOutMutation.isPending} onClick={() => signOutMutation.mutate()}>
        Sign out
      </button>
    </div>
  );
}
