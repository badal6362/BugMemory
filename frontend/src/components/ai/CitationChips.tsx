import { Link2 } from "lucide-react";
import type { RetrievedChunkDto } from "@/api/types";

interface CitationChipsProps {
  citedChunkIds: number[];
  retrievedChunks: RetrievedChunkDto[];
  onCiteChunk?: (chunkId: number) => void;
}

export function CitationChips({
  citedChunkIds,
  retrievedChunks,
  onCiteChunk,
}: CitationChipsProps) {
  const chunkMap = new Map(retrievedChunks.map((c) => [c.chunkId, c]));
  // Defense-in-depth: only render citations whose ID exists in retrievedChunks
  const validIds = citedChunkIds.filter((id) => chunkMap.has(id));

  if (validIds.length === 0) {
    return null;
  }

  return (
    <div className="flex flex-wrap items-center gap-2 pt-1" aria-label="Evidence citations">
      <span className="text-xs font-medium text-[var(--text-secondary)]">Citations:</span>
      {validIds.map((id) => {
        const chunk = chunkMap.get(id)!;
        return (
          <a
            key={id}
            href={`#chunk-${id}`}
            onClick={(e) => {
              if (onCiteChunk) {
                e.preventDefault();
                onCiteChunk(id);
              }
            }}
            data-testid={`citation-chip-${id}`}
            className="inline-flex items-center gap-1 rounded-full border border-[var(--border-strong)] bg-[var(--bg-elevated)] px-2.5 py-0.5 font-mono text-xs text-[var(--accent-primary)] hover:border-[var(--accent-primary)] hover:underline"
          >
            <Link2 className="h-3 w-3" aria-hidden="true" />
            <span>
              chunk #{id} ({chunk.chunkType})
            </span>
          </a>
        );
      })}
    </div>
  );
}
