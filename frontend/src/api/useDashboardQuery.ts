import { useEffect } from "react";
import { useQuery, useQueryClient } from "@tanstack/react-query";
import { errorStatus, fetchSession } from "./dashboard";

export const useSession = () => useQuery({ queryKey: ["session"], queryFn: fetchSession, staleTime: 60_000 });

/** Loads data for the signed-in user, keeps it fresh, and returns to the sign-in prompt if the session has ended. */
export function useDashboardQuery<T>(key: unknown[], load: () => Promise<T>, refetchInterval = 10_000) {
  const client = useQueryClient();
  const query = useQuery({
    queryKey: ["dashboard", ...key],
    queryFn: load,
    refetchInterval,
    retry: (failures, error) => {
      const status = errorStatus(error);
      return failures < 2 && (status === undefined || status >= 500);
    },
  });
  const expired = errorStatus(query.error) === 401;
  useEffect(() => {
    if (expired) {
      client.invalidateQueries({ queryKey: ["session"] });
    }
  }, [expired, client]);
  return query;
}
