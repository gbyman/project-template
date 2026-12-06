import { useMutation, useQueryClient, type QueryKey } from '@tanstack/react-query'

/** 성공하면 queryKey(보통 feature 의 xxxKeys.all)를 invalidate 하는 mutation. mutateAsync 는 다시 읽기까지 기다린다 */
export function useInvalidatingMutation<TData, TVariables>(
  queryKey: QueryKey,
  mutationFn: (variables: TVariables) => Promise<TData>,
) {
  const qc = useQueryClient()
  return useMutation({
    mutationFn,
    onSuccess: () => qc.invalidateQueries({ queryKey }),
  })
}
