"use client";

import { useEffect, useRef, useState } from "react";
import { isAbortError } from "@/lib/errors";
import { describeGovError, isSessionOver } from "@/services/gov";

/**
 * Loads portal data again whenever {@code key} changes. Until the new answer arrives the previous
 * one stays, so charts don't flash.
 */
export function useGovData<T>(key: string, load: (signal: AbortSignal) => Promise<T>, onSessionOver: () => void) {
  const [state, setState] = useState<{ key: string | null; data: T | undefined; error: string | null }>({
    key: null,
    data: undefined,
    error: null,
  });
  const latest = useRef({ load, onSessionOver });
  useEffect(() => {
    latest.current = { load, onSessionOver };
  });

  useEffect(() => {
    const controller = new AbortController();
    latest.current
      .load(controller.signal)
      .then((data) => {
        if (!controller.signal.aborted) setState({ key, data, error: null });
      })
      .catch((error: unknown) => {
        if (controller.signal.aborted || isAbortError(error)) return;
        if (isSessionOver(error)) latest.current.onSessionOver();
        else setState((s) => ({ key, data: s.data, error: describeGovError(error) }));
      });
    return () => controller.abort();
  }, [key]);

  return { data: state.data, error: state.error, loading: state.key !== key, setData: (data: T) => setState((s) => ({ ...s, data })) };
}
