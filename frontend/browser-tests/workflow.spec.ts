import {test,expect,syntheticApi,login,type Mode} from './fixture';
for(const mode of ['MEAN','PERCENTILE','BOTH'] as Mode[]) {
  test(`${mode}: generate, recover saved draft after reload, publish, then view participant cards`,async({page})=>{
    const state=await syntheticApi(page);
    await login(page,'admin');
    await page.getByRole('button',{name:'Edit future release settings',exact:true}).click();
    await page.getByLabel('Statistics to release').selectOption(mode);
    await expect(page.getByLabel('Mean epsilon',{exact:true}))[mode==='PERCENTILE'?'toBeHidden':'toBeVisible']();
    await expect(page.getByLabel('Whole histogram epsilon',{exact:true}))[mode==='MEAN'?'toBeHidden':'toBeVisible']();
    await page.getByLabel('I have reviewed these demo settings.',{exact:false}).check();
    await page.getByRole('button',{name:'Save settings',exact:true}).click();
    await expect(page.getByRole('button',{name:'Edit future release settings',exact:true})).toBeVisible();
    await page.getByRole('button',{name:'Next',exact:true}).click();
    await page.getByRole('button',{name:'Validate and review cost',exact:true}).click();
    await expect(page.getByText(`Combined additional cost: ${mode==='BOTH'?2:1} ε`,{exact:true})).toBeVisible();
    await expect(page.getByRole('button',{name:'Next',exact:true})).toBeDisabled();
    await page.getByLabel('I have reviewed every snapshot, measurement setting and the combined cost.').check();
    await page.getByRole('button',{name:'Next',exact:true}).click();
    await page.getByRole('button',{name:'Generate reviewed drafts',exact:true}).click();
    await expect(page.getByRole('heading',{name:'Publish saved drafts',exact:true})).toBeVisible();
    await page.reload();
    await page.getByLabel('Draft to review').selectOption('1');
    await expect(page.getByText('Additional publication cost: 0 ε',{exact:false})).toBeVisible();
    await page.getByLabel('I reviewed this draft and want to make it the published comparison.').check();
    await page.getByRole('button',{name:'Publish saved draft',exact:true}).click();
    await expect(page.getByText('Release #1 published. No additional privacy budget was spent.',{exact:true})).toBeVisible();
    expect(state.generations).toBe(1);expect(state.publishes).toBe(1);
    await page.getByRole('button',{name:'Sign out',exact:true}).click();
    await login(page,'participant');
    await expect(page.getByRole('heading',{name:'Your score',exact:true})).toBeVisible();
    await expect(page.getByRole('heading',{name:'Population average',exact:true})).toHaveCount(mode==='PERCENTILE'?0:1);
    await expect(page.getByRole('heading',{name:'Estimated percentile',exact:true})).toHaveCount(mode==='MEAN'?0:1);
    if(mode!=='PERCENTILE') {
      const plot=page.getByRole('img',{name:/Your score and protected study average/});
      await expect(plot.locator('.plot-reference')).toHaveCount(1);
      await expect(plot.locator('circle')).toHaveCount(1);
    }
    expect(state.unexpected).toEqual([]);
  });
}
test('a blocked draft publication displays the error and can be retried without generation',async({page})=>{
  const state=await syntheticApi(page);state.generated=true;state.blockPublish=true;
  await login(page,'admin');await page.getByLabel('Draft to review').selectOption('1');
  await page.getByLabel('I reviewed this draft and want to make it the published comparison.').check();
  await page.getByRole('button',{name:'Publish saved draft',exact:true}).click();
  await expect(page.getByRole('alert')).toContainText('Source snapshot changed');expect(state.published).toBe(false);
  state.blockPublish=false;await page.getByRole('button',{name:'Publish saved draft',exact:true}).click();
  await expect(page.getByText('No unpublished drafts.',{exact:true})).toBeVisible();expect(state.generations).toBe(0);expect(state.unexpected).toEqual([]);
});
test('participant account cannot open admin controls',async({page})=>{
  const state=await syntheticApi(page);await login(page,'participant');await page.goto('/admin');
  await expect(page.getByRole('heading',{name:'Access restricted'})).toBeVisible();
  await expect(page.getByRole('heading',{name:'Saved drafts',exact:true})).toHaveCount(0);expect(state.unexpected).toEqual([]);
});
